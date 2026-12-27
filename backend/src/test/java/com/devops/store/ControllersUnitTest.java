package com.devops.store;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import com.devops.store.admin.AdminAuditService;
import com.devops.store.admin.AdminController;
import com.devops.store.admin.AdminDtos;
import com.devops.store.auth.AuthController;
import com.devops.store.auth.AuthDtos;
import com.devops.store.auth.AuthService;
import com.devops.store.auth.Role;
import com.devops.store.cart.CartController;
import com.devops.store.cart.CartDtos;
import com.devops.store.cart.CartService;
import com.devops.store.catalog.CatalogController;
import com.devops.store.catalog.CatalogDtos;
import com.devops.store.catalog.CatalogService;
import com.devops.store.common.GlobalExceptionHandler;
import com.devops.store.common.PagedResponse;
import com.devops.store.order.CheckoutResult;
import com.devops.store.order.OrderController;
import com.devops.store.order.OrderDtos;
import com.devops.store.order.OrderService;
import com.devops.store.order.OrderStatus;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class ControllersUnitTest {

    @Mock
    private AuthService authService;
    @Mock
    private CatalogService catalogService;
    @Mock
    private CartService cartService;
    @Mock
    private OrderService orderService;
    @Mock
    private AdminAuditService adminAuditService;

    private MockMvc mvc(Object controller) {
        return MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    void authControllerEndpoints() throws Exception {
        MockMvc mockMvc = mvc(new AuthController(authService));
        var profile = new AuthDtos.UserProfile(1L, "ada@devopsstore.local", "Ada", Role.CUSTOMER);
        var authResp = new AuthDtos.AuthResponse("jwt-123", profile);

        when(authService.register(any())).thenReturn(authResp);
        when(authService.login(any())).thenReturn(authResp);
        when(authService.currentUser("ada@devopsstore.local")).thenReturn(profile);

        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fullName\":\"Ada\",\"email\":\"ada@devopsstore.local\",\"password\":\"StrongPass123!\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.token").value("jwt-123"));

        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"ada@devopsstore.local\",\"password\":\"StrongPass123!\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user.email").value("ada@devopsstore.local"));

        mockMvc.perform(get("/api/v1/auth/me")
                        .principal(new UsernamePasswordAuthenticationToken("ada@devopsstore.local", null)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("CUSTOMER"));
    }

    @Test
    void catalogControllerEndpoints() throws Exception {
        MockMvc mockMvc = mvc(new CatalogController(catalogService));
        var cat = new CatalogDtos.CategoryResponse(1L, "Cloud Hardware", "cloud-hardware", "Desc");
        var prod = new CatalogDtos.ProductResponse(
                10L, "HW-1", "Node", "Desc", new BigDecimal("499.00"), 10, null, true, true, false, 1L, "Cloud Hardware", "cloud-hardware"
        );
        var paged = new PagedResponse<>(List.of(prod), 0, 8, 1L, 1, false, false, "featured");

        when(catalogService.listCategories()).thenReturn(List.of(cat));
        when(catalogService.searchProducts("cloud-hardware", "node", null, null, null, null, null))
                .thenReturn(List.of(prod));
        when(catalogService.searchProductsPaged("cloud-hardware", "node", null, null, true, true, "price_asc", 0, 8))
                .thenReturn(paged);
        when(catalogService.getProduct(10L)).thenReturn(prod);

        mockMvc.perform(get("/api/v1/categories"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].slug").value("cloud-hardware"));

        mockMvc.perform(get("/api/v1/products").param("category", "cloud-hardware").param("q", "node"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].sku").value("HW-1"));

        mockMvc.perform(get("/api/v1/products/search")
                        .param("category", "cloud-hardware")
                        .param("q", "node")
                        .param("featured", "true")
                        .param("inStock", "true")
                        .param("sort", "price_asc")
                        .param("page", "0")
                        .param("size", "8"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].sku").value("HW-1"))
                .andExpect(jsonPath("$.totalElements").value(1));

        mockMvc.perform(get("/api/v1/products/10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Node"));
    }

    @Test
    void clientMistakesReturn4xxInTheStandardErrorEnvelope() throws Exception {
        MockMvc catalogMvc = mvc(new CatalogController(catalogService));
        MockMvc authMvc = mvc(new AuthController(authService));

        catalogMvc.perform(get("/api/v1/products/abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Invalid value for parameter: id"));
        catalogMvc.perform(get("/api/v1/products").param("minPrice", "cheap"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Invalid value for parameter: minPrice"));

        for (String body : List.of("{\"email\":", "")) {
            authMvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.message").value("Malformed or missing request body"));
        }
        authMvc.perform(post("/api/v1/auth/login").contentType(MediaType.TEXT_PLAIN).content("hi"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.status").value(415));
        authMvc.perform(delete("/api/v1/auth/login"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(header().string("Allow", "POST"))
                .andExpect(jsonPath("$.path").value("/api/v1/auth/login"));
    }

    @Test
    void cartControllerEndpoints() throws Exception {
        MockMvc mockMvc = mvc(new CartController(cartService));
        var principal = new UsernamePasswordAuthenticationToken("cust@devopsstore.local", null);
        var cart = new CartDtos.CartResponse(List.of(), 0, BigDecimal.ZERO);

        when(cartService.getCart("cust@devopsstore.local")).thenReturn(cart);
        when(cartService.addItem(eq("cust@devopsstore.local"), any())).thenReturn(cart);
        when(cartService.updateQuantity("cust@devopsstore.local", 5L, 3)).thenReturn(cart);
        when(cartService.removeItem("cust@devopsstore.local", 5L)).thenReturn(cart);

        mockMvc.perform(get("/api/v1/cart").principal(principal)).andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/cart/items").principal(principal)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"productId\":10,\"quantity\":1}"))
                .andExpect(status().isOk());
        mockMvc.perform(patch("/api/v1/cart/items/5").principal(principal)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quantity\":3}"))
                .andExpect(status().isOk());
        mockMvc.perform(delete("/api/v1/cart/items/5").principal(principal)).andExpect(status().isOk());
        mockMvc.perform(delete("/api/v1/cart").principal(principal)).andExpect(status().isNoContent());
        verify(cartService).clearCart("cust@devopsstore.local");
    }

    @Test
    void orderAndAdminControllerEndpoints() throws Exception {
        MockMvc orderMvc = mvc(new OrderController(orderService));
        MockMvc adminMvc = mvc(new AdminController(catalogService, orderService, adminAuditService));
        var principal = new UsernamePasswordAuthenticationToken("cust@devopsstore.local", null);

        var order = new OrderDtos.OrderResponse(
                1L, "ORD-AABBCCDD", "cust@devopsstore.local", OrderStatus.PAID,
                new BigDecimal("68.00"), "123 Cloud Lane", "TRK-11223344",
                Instant.now(), Instant.now(), List.of()
        );
        var prod = new CatalogDtos.ProductResponse(
                10L, "HW-1", "Node", "Desc", new BigDecimal("499.00"), 15, null, true, true, false, 1L, "Cloud Hardware", "cloud-hardware"
        );

        when(orderService.checkout(eq("cust@devopsstore.local"), any(), eq("key-1")))
                .thenReturn(new CheckoutResult(order, false));
        when(orderService.checkout(eq("cust@devopsstore.local"), any(), eq("key-replay")))
                .thenReturn(new CheckoutResult(order, true));
        when(orderService.listMyOrders("cust@devopsstore.local")).thenReturn(List.of(order));
        when(orderService.trackOrder("cust@devopsstore.local", "ORD-AABBCCDD")).thenReturn(order);
        when(orderService.listAllOrders()).thenReturn(List.of(order));
        when(orderService.updateStatus(eq(1L), any())).thenReturn(order);
        when(catalogService.listAllForAdmin()).thenReturn(List.of(prod));
        when(catalogService.createProduct(any())).thenReturn(prod);
        when(catalogService.updateProduct(eq(10L), any())).thenReturn(prod);
        when(catalogService.updateStock(10L, 25)).thenReturn(prod);
        when(catalogService.updateFeatured(10L, true)).thenReturn(prod);

        orderMvc.perform(post("/api/v1/orders/checkout").principal(principal)
                        .header("Idempotency-Key", "key-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"shippingAddress\":\"123 Cloud Lane\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.orderNumber").value("ORD-AABBCCDD"));

        orderMvc.perform(post("/api/v1/orders/checkout").principal(principal)
                        .header("Idempotency-Key", "key-replay")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"shippingAddress\":\"123 Cloud Lane\"}"))
                .andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                        .header().string("Idempotency-Replayed", "true"));

        orderMvc.perform(get("/api/v1/orders").principal(principal)).andExpect(status().isOk());
        orderMvc.perform(get("/api/v1/orders/track/ORD-AABBCCDD").principal(principal)).andExpect(status().isOk());

        adminMvc.perform(get("/api/v1/admin/products")).andExpect(status().isOk());
        adminMvc.perform(post("/api/v1/admin/products")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sku\":\"HW-1\",\"name\":\"Node\",\"description\":\"Desc\",\"price\":499.00,\"stockQuantity\":10,\"imageUrl\":null,\"active\":true,\"categoryId\":1}"))
                .andExpect(status().isCreated());
        adminMvc.perform(put("/api/v1/admin/products/10")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sku\":\"HW-1\",\"name\":\"Node\",\"description\":\"Desc\",\"price\":499.00,\"stockQuantity\":10,\"imageUrl\":null,\"active\":true,\"categoryId\":1}"))
                .andExpect(status().isOk());
        adminMvc.perform(patch("/api/v1/admin/products/10/stock")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"stockQuantity\":25}"))
                .andExpect(status().isOk());
        adminMvc.perform(patch("/api/v1/admin/products/10/featured")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"featured\":true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.featured").value(true));
        adminMvc.perform(get("/api/v1/admin/orders")).andExpect(status().isOk());
        adminMvc.perform(patch("/api/v1/admin/orders/1/status")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"SHIPPED\",\"trackingNumber\":\"TRK-999\"}"))
                .andExpect(status().isOk());

        var auditItem = new AdminDtos.AuditLogResponse(
                1L, "admin@devopsstore.local", "PRODUCT_CREATED", "PRODUCT", 10L, "corr-1", "sku=HW-1", Instant.now()
        );
        when(adminAuditService.listAuditLogs(null, null, 0, 20))
                .thenReturn(new PagedResponse<>(List.of(auditItem), 0, 20, 1L, 1, false, false, "created_at_desc"));
        adminMvc.perform(get("/api/v1/admin/audit-logs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].action").value("PRODUCT_CREATED"));
    }
}
