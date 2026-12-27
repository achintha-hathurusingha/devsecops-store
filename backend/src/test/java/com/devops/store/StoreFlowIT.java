package com.devops.store;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import javax.sql.DataSource;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.availability.AvailabilityChangeEvent;
import org.springframework.boot.availability.ReadinessState;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.mysql.MySQLContainer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Import(StoreFlowIT.LocalMySqlConfig.class)
class StoreFlowIT {

    @TestConfiguration(proxyBeanMethods = false)
    @ConditionalOnProperty(
            name = "store.it.external",
            havingValue = "false",
            matchIfMissing = true
    )
    static class LocalMySqlConfig {

        @Bean
        @ServiceConnection
        MySQLContainer mysql() {
            return new MySQLContainer("mysql:8.4")
                    .withDatabaseName("devops_store_test")
                    .withUsername("test_user")
                    .withPassword("test_pass");
        }
    }

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.cache.type", () -> "simple");
        registry.add("management.health.redis.enabled", () -> "false");
        registry.add("app.jwt.secret", () -> "integration-test-jwt-secret-key-at-least-32-bytes");
        registry.add("app.seed.enabled", () -> "true");
        registry.add("app.seed.admin-email", () -> "admin@devopsstore.local");
        registry.add("app.seed.admin-password", () -> "AdminTestPass123!");
        registry.add("app.seed.customer-email", () -> "customer@devopsstore.local");
        registry.add("app.seed.customer-password", () -> "CustomerTestPass123!");
        registry.add("app.scheduling.enabled", () -> "false");
        registry.add("app.release.environment", () -> "integration-test");
        registry.add("app.release.commit", () -> "it-commit-sha");
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private DataSource dataSource;

    @Autowired
    private ApplicationContext applicationContext;

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void endToEndStorefrontCartCheckoutAndAdminFlow() throws Exception {
        // 1. Actuator health, release info & public catalog seeded by Flyway V2 + V3
        mockMvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));

        mockMvc.perform(get("/actuator/info"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.release.environment").value("integration-test"))
                .andExpect(jsonPath("$.release.commit").value("it-commit-sha"));

        mockMvc.perform(get("/api/v1/categories"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(4));

        // Legacy array contract preserved
        MvcResult productsRes = mockMvc.perform(get("/api/v1/products").param("q", "Keyboard"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].sku").value("DEV-MECH-75"))
                .andExpect(jsonPath("$[0].featured").value(true))
                .andReturn();

        JsonNode productsJson = objectMapper.readTree(productsRes.getResponse().getContentAsString());
        long productId = productsJson.get(0).get("id").asLong();
        int initialStock = productsJson.get(0).get("stockQuantity").asInt();

        // Paginated search, featured/inStock filters, deterministic sorting, invalid sort rejected
        mockMvc.perform(get("/api/v1/products/search")
                        .param("featured", "true")
                        .param("inStock", "true")
                        .param("sort", "price_asc")
                        .param("page", "0")
                        .param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.sort").value("price_asc"));

        mockMvc.perform(get("/api/v1/products/search").param("sort", "invalid_sort"))
                .andExpect(status().isBadRequest());

        // 2. Register a new customer and verify /auth/me
        String customerToken = registerCustomer("Grace Hopper", "grace-" + uniqueSuffix() + "@devopsstore.local");

        mockMvc.perform(get("/api/v1/auth/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken))
                .andExpect(status().isOk());

        // 3. Customer denied admin endpoints, featured toggle, audit logs, and actuator metrics
        mockMvc.perform(get("/api/v1/admin/orders")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/admin/audit-logs")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(patch("/api/v1/admin/products/" + productId + "/featured")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"featured\":false}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/actuator/metrics")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken))
                .andExpect(status().isForbidden());

        // 4. Add to cart and checkout (legacy call without Idempotency-Key)
        mockMvc.perform(post("/api/v1/cart/items")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"productId\":" + productId + ",\"quantity\":2}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalItems").value(2))
                .andExpect(jsonPath("$.cartSignature").isNotEmpty());

        MvcResult checkoutRes = mockMvc.perform(post("/api/v1/orders/checkout")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"shippingAddress\":\"42 DevOps Way, Moratuwa\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PAID"))
                .andReturn();

        JsonNode orderJson = objectMapper.readTree(checkoutRes.getResponse().getContentAsString());
        long orderId = orderJson.get("id").asLong();
        String orderNumber = orderJson.get("orderNumber").asText();
        assertThat(orderNumber).startsWith("ORD-");

        mockMvc.perform(get("/api/v1/products/" + productId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.stockQuantity").value(initialStock - 2));

        mockMvc.perform(get("/api/v1/orders/track/" + orderNumber)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.orderNumber").value(orderNumber));

        // 5. Login as seeded Admin, verify metrics access, update order/stock/featured, check audit logs
        String adminToken = loginAdmin();

        mockMvc.perform(get("/actuator/metrics")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk());

        mockMvc.perform(patch("/api/v1/admin/orders/" + orderId + "/status")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .header("X-Correlation-Id", "it-admin-order-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"SHIPPED\",\"trackingNumber\":\"TRK-MY-9988\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SHIPPED"))
                .andExpect(jsonPath("$.trackingNumber").value("TRK-MY-9988"));

        mockMvc.perform(patch("/api/v1/admin/products/" + productId + "/featured")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"featured\":true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.featured").value(true));

        mockMvc.perform(patch("/api/v1/admin/products/" + productId + "/stock")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"stockQuantity\":50}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.stockQuantity").value(50));

        mockMvc.perform(get("/api/v1/admin/audit-logs")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .param("action", "ORDER_STATUS_UPDATED"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].actorEmail").value("admin@devopsstore.local"))
                .andExpect(jsonPath("$.items[0].correlationId").value("it-admin-order-1"));
    }

    @Test
    void concurrentMultiProductCheckoutPreventsOverselling() throws Exception {
        String adminToken = loginAdmin();
        long p1 = createTestProduct(adminToken, "CONC-A-" + uniqueSuffix(), "Concurrent A", new BigDecimal("25.00"), 3);
        long p2 = createTestProduct(adminToken, "CONC-B-" + uniqueSuffix(), "Concurrent B", new BigDecimal("30.00"), 3);

        String cust1 = registerCustomer("Race One", "race1-" + uniqueSuffix() + "@devopsstore.local");
        String cust2 = registerCustomer("Race Two", "race2-" + uniqueSuffix() + "@devopsstore.local");

        // Opposite cart insertion order: [P1, P2] vs [P2, P1]
        addToCart(cust1, p1, 2);
        addToCart(cust1, p2, 2);
        addToCart(cust2, p2, 2);
        addToCart(cust2, p1, 2);

        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            List<Future<Integer>> futures = List.of(
                    pool.submit(() -> fireCheckout(cust1, "1 Race Lane", null, null, ready, go)),
                    pool.submit(() -> fireCheckout(cust2, "2 Race Lane", null, null, ready, go))
            );
            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            go.countDown();

            List<Integer> statuses = new ArrayList<>();
            for (Future<Integer> f : futures) {
                statuses.add(f.get(30, TimeUnit.SECONDS));
            }
            assertThat(statuses).containsExactlyInAnyOrder(201, 400);
        } finally {
            pool.shutdownNow();
        }

        int stock1 = jdbcTemplate.queryForObject("SELECT stock_quantity FROM products WHERE id = ?", Integer.class, p1);
        int stock2 = jdbcTemplate.queryForObject("SELECT stock_quantity FROM products WHERE id = ?", Integer.class, p2);
        assertThat(stock1).isEqualTo(1);
        assertThat(stock2).isEqualTo(1);
    }

    @Test
    void idempotentCheckoutReplaysAfterClearRejectsMismatchAndHandlesSimultaneousDuplicates() throws Exception {
        String adminToken = loginAdmin();
        long p1 = createTestProduct(adminToken, "IDEM-A-" + uniqueSuffix(), "Laptop", new BigDecimal("999.00"), 10);
        long p2 = createTestProduct(adminToken, "IDEM-B-" + uniqueSuffix(), "Keyboard", new BigDecimal("99.00"), 10);

        String custA = registerCustomer("Idem A", "idema-" + uniqueSuffix() + "@devopsstore.local");
        String cartSig = addToCartAndGetSignature(custA, p1, 1);
        String keyA = "idem-" + uniqueSuffix();

        // 1. Fresh checkout with Idempotency-Key + cartSignature
        MvcResult first = mockMvc.perform(post("/api/v1/orders/checkout")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + custA)
                        .header("Idempotency-Key", keyA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"shippingAddress\":\"100 Cloud Ave\",\"cartSignature\":\"" + cartSig + "\"}"))
                .andExpect(status().isCreated())
                .andReturn();
        String orderNumber = objectMapper.readTree(first.getResponse().getContentAsString()).get("orderNumber").asText();

        // 2. Retry after cart cleared WITH cartSignature -> 200 OK replayed
        mockMvc.perform(post("/api/v1/orders/checkout")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + custA)
                        .header("Idempotency-Key", keyA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"shippingAddress\":\"100 Cloud Ave\",\"cartSignature\":\"" + cartSig + "\"}"))
                .andExpect(status().isOk())
                .andExpect(header().string("Idempotency-Replayed", "true"))
                .andExpect(jsonPath("$.orderNumber").value(orderNumber));

        // 3. Retry after cart cleared WITHOUT cartSignature -> 200 OK replayed
        mockMvc.perform(post("/api/v1/orders/checkout")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + custA)
                        .header("Idempotency-Key", keyA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"shippingAddress\":\"100 Cloud Ave\"}"))
                .andExpect(status().isOk())
                .andExpect(header().string("Idempotency-Replayed", "true"))
                .andExpect(jsonPath("$.orderNumber").value(orderNumber));

        // 4. Different address with same key -> 409 Conflict
        mockMvc.perform(post("/api/v1/orders/checkout")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + custA)
                        .header("Idempotency-Key", keyA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"shippingAddress\":\"999 Different Rd\",\"cartSignature\":\"" + cartSig + "\"}"))
                .andExpect(status().isConflict());

        // 5. New cart (Keyboard x 2) reusing keyA -> 409 Conflict
        addToCart(custA, p2, 2);
        mockMvc.perform(post("/api/v1/orders/checkout")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + custA)
                        .header("Idempotency-Key", keyA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"shippingAddress\":\"100 Cloud Ave\"}"))
                .andExpect(status().isConflict());

        // 6. Simultaneous duplicate POST with identical key -> exactly 1 order created, stock decremented once
        String custB = registerCustomer("Idem B", "idemb-" + uniqueSuffix() + "@devopsstore.local");
        String sigB = addToCartAndGetSignature(custB, p2, 2);
        String keyB = "race-idem-" + uniqueSuffix();

        String addrB = "200 Cloud Ave " + uniqueSuffix();
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            List<Future<Integer>> futures = List.of(
                    pool.submit(() -> fireCheckout(custB, addrB, keyB, sigB, ready, go)),
                    pool.submit(() -> fireCheckout(custB, addrB, keyB, sigB, ready, go))
            );
            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            go.countDown();

            for (Future<Integer> f : futures) {
                assertThat(f.get(30, TimeUnit.SECONDS)).isIn(200, 201, 409);
            }
        } finally {
            pool.shutdownNow();
        }

        int stockB = jdbcTemplate.queryForObject("SELECT stock_quantity FROM products WHERE id = ?", Integer.class, p2);
        assertThat(stockB).isEqualTo(8);
        Integer custBOrders = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM orders o WHERE o.shipping_address = ?",
                Integer.class,
                addrB
        );
        assertThat(custBOrders).isEqualTo(1);
    }

    @Test
    void correlationIdSanitizationUntrustedForwardedHeadersAndReadinessTransition() throws Exception {
        mockMvc.perform(get("/api/v1/categories").header("X-Correlation-Id", "valid-corr_1.2"))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Correlation-Id", "valid-corr_1.2"));

        MvcResult injected = mockMvc.perform(get("/api/v1/categories")
                        .header("X-Correlation-Id", "bad\r\ninjected"))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(injected.getResponse().getHeader("X-Correlation-Id")).matches("^[0-9a-f-]{36}$");

        // Under default FORWARD_HEADERS_STRATEGY=none, untrusted forwarded headers are ignored
        MvcResult forwarded = mockMvc.perform(get("/api/v1/categories")
                        .header("X-Forwarded-For", "198.51.100.42")
                        .header("X-Forwarded-Proto", "https"))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(forwarded.getRequest().getScheme()).isEqualTo("http");
        assertThat(forwarded.getRequest().getRemoteAddr()).isNotEqualTo("198.51.100.42");

        // Graceful shutdown readiness probe transitions to 503 while liveness stays 200
        AvailabilityChangeEvent.publish(applicationContext, ReadinessState.REFUSING_TRAFFIC);
        try {
            mockMvc.perform(get("/actuator/health/readiness"))
                    .andExpect(status().isServiceUnavailable());
            mockMvc.perform(get("/actuator/health/liveness"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("UP"));
        } finally {
            AvailabilityChangeEvent.publish(applicationContext, ReadinessState.ACCEPTING_TRAFFIC);
        }
    }

    @Test
    void rollingDeploymentCompatibilityWithLegacyV1WritesAndCheckConstraint() throws Exception {
        String legacySku = "LEGACY-" + uniqueSuffix();
        jdbcTemplate.update(
                "INSERT INTO products (sku, name, description, price, stock_quantity, active, category_id) "
                        + "VALUES (?, 'Legacy Product', 'Inserted by v1', 40.00, 5, TRUE, 1)",
                legacySku
        );
        Long legacyId = jdbcTemplate.queryForObject(
                "SELECT id FROM products WHERE sku = ?", Long.class, legacySku
        );
        Boolean featured = jdbcTemplate.queryForObject(
                "SELECT featured FROM products WHERE id = ?", Boolean.class, legacyId
        );
        Long version = jdbcTemplate.queryForObject(
                "SELECT version FROM products WHERE id = ?", Long.class, legacyId
        );
        assertThat(featured).isFalse();
        assertThat(version).isZero();

        // Simulate v1 decrementing stock WITHOUT touching version column
        String customerToken = registerCustomer("Compat User", "compat-" + uniqueSuffix() + "@devopsstore.local");
        addToCart(customerToken, legacyId, 2);
        jdbcTemplate.update("UPDATE products SET stock_quantity = 1 WHERE id = ?", legacyId);

        // v2 checkout reads authoritative stock (1) under FOR UPDATE and rejects quantity 2
        mockMvc.perform(post("/api/v1/orders/checkout")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"shippingAddress\":\"10 Rollout Street\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Insufficient stock for product: Legacy Product"));

        // MySQL CHECK (stock_quantity >= 0) rejects negative stock directly (error 3819)
        assertThatThrownBy(() -> jdbcTemplate.update(
                "UPDATE products SET stock_quantity = -1 WHERE id = ?", legacyId))
                .isInstanceOf(DataAccessException.class)
                .hasMessageContaining("chk_products_stock_non_negative");
    }

    @Test
    void securityControlsEnforceStatelessBearerAuthAndStrictCors() throws Exception {
        MvcResult unauthResult = mockMvc.perform(get("/api/v1/auth/me"))
                .andExpect(status().is4xxClientError())
                .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE))
                .andReturn();
        assertThat(unauthResult.getRequest().getSession(false)).isNull();

        String basicCreds = Base64.getEncoder()
                .encodeToString("admin@devopsstore.local:AdminTestPass123!".getBytes(StandardCharsets.UTF_8));
        mockMvc.perform(get("/api/v1/auth/me")
                        .header(HttpHeaders.AUTHORIZATION, "Basic " + basicCreds))
                .andExpect(status().is4xxClientError());

        mockMvc.perform(get("/api/v1/auth/me")
                        .cookie(new Cookie("JSESSIONID", "forged-session-id")))
                .andExpect(status().is4xxClientError());

        mockMvc.perform(options("/api/v1/products")
                        .header(HttpHeaders.ORIGIN, "http://localhost:5173")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, "http://localhost:5173"))
                .andExpect(header().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_CREDENTIALS));

        mockMvc.perform(options("/api/v1/products")
                        .header(HttpHeaders.ORIGIN, "https://evil.example.com")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET"))
                .andExpect(status().isForbidden())
                .andExpect(header().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN));
    }

    @Test
    void contendedCheckoutSellsAllAvailableStock() throws Exception {
        int buyers = 8;
        long productId = createTestProduct(
                loginAdmin(), "HOT-" + uniqueSuffix(), "Hot Item", new BigDecimal("10.00"), buyers);
        List<String> tokens = new ArrayList<>();
        for (int i = 0; i < buyers; i++) {
            String token = registerCustomer("Buyer " + i, "hot" + i + "-" + uniqueSuffix() + "@devopsstore.local");
            addToCart(token, productId, 1);
            tokens.add(token);
        }

        // Nobody may be turned away with a 409 while stock remains.
        assertThat(checkoutSimultaneously(tokens)).hasSize(buyers).containsOnly(201);
        assertThat(stockOf(productId)).isZero();
    }

    @Test
    void checkoutUsesStockCommittedByLegacyWriterWhileItWaitedForTheLock() throws Exception {
        long productId = createTestProduct(
                loginAdmin(), "STALE-" + uniqueSuffix(), "Stale Item", new BigDecimal("10.00"), 5);
        String token = registerCustomer("Stale Buyer", "stale-" + uniqueSuffix() + "@devopsstore.local");
        addToCart(token, productId, 2);

        ExecutorService pool = Executors.newSingleThreadExecutor();
        try (Connection legacy = dataSource.getConnection()) {
            legacy.setAutoCommit(false);
            try (Statement st = legacy.createStatement()) {
                // Like v1: changes stock without bumping version, and holds the row lock until commit.
                st.executeUpdate("UPDATE products SET stock_quantity = 1 WHERE id = " + productId);
            }
            Future<Integer> checkout = pool.submit(() -> fireCheckout(
                    token, "5 Stale Street", null, null, new CountDownLatch(1), new CountDownLatch(0)));
            assertThatThrownBy(() -> checkout.get(2, TimeUnit.SECONDS)).isInstanceOf(TimeoutException.class);
            legacy.commit();
            legacy.setAutoCommit(true);

            assertThat(checkout.get(30, TimeUnit.SECONDS)).isEqualTo(400);
        } finally {
            pool.shutdownNow();
        }
        assertThat(stockOf(productId)).isEqualTo(1);
    }

    @Test
    void simultaneousCheckoutsOfOneCartWithoutKeyCreateOneOrder() throws Exception {
        long productId = createTestProduct(
                loginAdmin(), "TWICE-" + uniqueSuffix(), "Double Click", new BigDecimal("10.00"), 10);
        String token = registerCustomer("Double Clicker", "twice-" + uniqueSuffix() + "@devopsstore.local");
        addToCart(token, productId, 3);

        assertThat(checkoutSimultaneously(List.of(token, token))).containsExactlyInAnyOrder(201, 400);
        assertThat(stockOf(productId)).isEqualTo(7);
    }

    @Test
    void cancellingReturnsStockOnceAndIsFinal() throws Exception {
        String adminToken = loginAdmin();
        long productId = createTestProduct(
                adminToken, "CANCEL-" + uniqueSuffix(), "Cancelled Item", new BigDecimal("10.00"), 5);
        String token = registerCustomer("Canceller", "cancel-" + uniqueSuffix() + "@devopsstore.local");
        addToCart(token, productId, 2);
        MvcResult res = mockMvc.perform(post("/api/v1/orders/checkout")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"shippingAddress\":\"7 Cancel Close\"}"))
                .andExpect(status().isCreated())
                .andReturn();
        long orderId = objectMapper.readTree(res.getResponse().getContentAsString()).get("id").asLong();
        // Cache the pre-cancellation stock so the test also covers eviction.
        mockMvc.perform(get("/api/v1/products/" + productId))
                .andExpect(jsonPath("$.stockQuantity").value(3));

        List<Integer> statuses = runSimultaneously(List.of(
                () -> updateOrderStatus(adminToken, orderId, "CANCELLED"),
                () -> updateOrderStatus(adminToken, orderId, "CANCELLED")));
        assertThat(statuses).containsOnly(200);
        assertThat(stockOf(productId)).isEqualTo(5);
        mockMvc.perform(get("/api/v1/products/" + productId))
                .andExpect(jsonPath("$.stockQuantity").value(5));

        assertThat(updateOrderStatus(adminToken, orderId, "PAID")).isEqualTo(409);
    }

    @Test
    void inactiveProductsAreHiddenAndClientMistakesAreNotServerErrors() throws Exception {
        long productId = createTestProduct(
                loginAdmin(), "HIDDEN-" + uniqueSuffix(), "Hidden Item", new BigDecimal("10.00"), 5);
        jdbcTemplate.update("UPDATE products SET active = FALSE WHERE id = ?", productId);

        mockMvc.perform(get("/api/v1/products/" + productId)).andExpect(status().isNotFound());
        mockMvc.perform(get("/api/v1/products/abc")).andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/v1/products/1/nope")).andExpect(status().isNotFound());
        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":"))
                .andExpect(status().isBadRequest());
    }

    private int stockOf(long productId) {
        return jdbcTemplate.queryForObject(
                "SELECT stock_quantity FROM products WHERE id = ?", Integer.class, productId);
    }

    private int updateOrderStatus(String adminToken, long orderId, String status) throws Exception {
        return mockMvc.perform(patch("/api/v1/admin/orders/" + orderId + "/status")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"" + status + "\"}"))
                .andReturn().getResponse().getStatus();
    }

    private List<Integer> checkoutSimultaneously(List<String> tokens) throws Exception {
        List<Callable<Integer>> calls = new ArrayList<>();
        for (String token : tokens) {
            calls.add(() -> fireCheckout(
                    token, "1 Contention Court", null, null, new CountDownLatch(1), new CountDownLatch(0)));
        }
        return runSimultaneously(calls);
    }

    private List<Integer> runSimultaneously(List<Callable<Integer>> calls) throws Exception {
        CyclicBarrier start = new CyclicBarrier(calls.size());
        ExecutorService pool = Executors.newFixedThreadPool(calls.size());
        try {
            List<Future<Integer>> futures = new ArrayList<>();
            for (Callable<Integer> call : calls) {
                futures.add(pool.submit(() -> {
                    start.await(10, TimeUnit.SECONDS);
                    return call.call();
                }));
            }
            List<Integer> results = new ArrayList<>();
            for (Future<Integer> future : futures) {
                results.add(future.get(30, TimeUnit.SECONDS));
            }
            return results;
        } finally {
            pool.shutdownNow();
        }
    }

    private String uniqueSuffix() {
        return UUID.randomUUID().toString().substring(0, 8);
    }

    private String registerCustomer(String name, String email) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fullName\":\"" + name + "\",\"email\":\"" + email + "\",\"password\":\"StrongPass123!\"}"))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString()).get("token").asText();
    }

    private String loginAdmin() throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"admin@devopsstore.local\",\"password\":\"AdminTestPass123!\"}"))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString()).get("token").asText();
    }

    private long createTestProduct(String adminToken, String sku, String name, BigDecimal price, int stock) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/admin/products")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sku\":\"" + sku + "\",\"name\":\"" + name + "\",\"description\":\"Test\",\"price\":"
                                + price + ",\"stockQuantity\":" + stock + ",\"imageUrl\":null,\"active\":true,\"categoryId\":1}"))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString()).get("id").asLong();
    }

    private void addToCart(String token, long productId, int quantity) throws Exception {
        addToCartAndGetSignature(token, productId, quantity);
    }

    private String addToCartAndGetSignature(String token, long productId, int quantity) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/cart/items")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"productId\":" + productId + ",\"quantity\":" + quantity + "}"))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString()).get("cartSignature").asText();
    }

    private int fireCheckout(
            String token,
            String address,
            String idempotencyKey,
            String cartSignature,
            CountDownLatch ready,
            CountDownLatch go
    ) throws Exception {
        ready.countDown();
        assertThat(go.await(10, TimeUnit.SECONDS)).isTrue();
        var req = post("/api/v1/orders/checkout")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON);
        if (idempotencyKey != null) {
            req.header("Idempotency-Key", idempotencyKey);
        }
        String body = cartSignature != null
                ? "{\"shippingAddress\":\"" + address + "\",\"cartSignature\":\"" + cartSignature + "\"}"
                : "{\"shippingAddress\":\"" + address + "\"}";
        return mockMvc.perform(req.content(body)).andReturn().getResponse().getStatus();
    }
}
