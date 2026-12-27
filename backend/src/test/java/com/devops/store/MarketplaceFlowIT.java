package com.devops.store;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Marketplace flows against real MySQL. The old shop's flows stay in {@link StoreFlowIT}. */
class MarketplaceFlowIT extends MySqlIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void sellerAppliesIsRejectedAppliesAgainAndIsApproved() throws Exception {
        String admin = loginAdmin();
        String email = uniqueEmail("seller");
        String seller = register(email);

        call(get("/api/v1/seller/profile"), seller, null).andExpect(status().isNotFound());
        long id = json(call(post("/api/v1/seller/profile"), seller, application("First Try"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PENDING"))).get("id").asLong();
        call(post("/api/v1/seller/profile"), seller, application("Too Soon")).andExpect(status().isConflict());

        call(post("/api/v1/admin/sellers/" + id + "/reject"), admin, "{\"reason\":\"Please add more detail\"}")
                .andExpect(status().isOk());
        call(get("/api/v1/seller/profile"), seller, null)
                .andExpect(jsonPath("$.status").value("REJECTED"))
                .andExpect(jsonPath("$.rejectionReason").value("Please add more detail"));

        call(post("/api/v1/seller/profile"), seller, application("Second Try"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(id))
                .andExpect(jsonPath("$.rejectionReason").isEmpty());
        call(get("/api/v1/admin/sellers").param("status", "PENDING").param("size", "50"), admin, null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[?(@.profile.id == " + id + ")].applicantEmail").value(email));
        call(post("/api/v1/admin/sellers/" + id + "/approve"), admin, null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.profile.status").value("APPROVED"));
        call(post("/api/v1/admin/sellers/" + id + "/reject"), admin, "{\"reason\":\"Changed my mind\"}")
                .andExpect(status().isConflict());

        List<String> audited = jdbcTemplate.queryForList(
                "SELECT action FROM admin_audit_logs WHERE entity_type = 'SELLER_PROFILE' AND entity_id = ? ORDER BY id",
                String.class, id);
        assertThat(audited).containsExactly("SELLER_REJECTED", "SELLER_APPROVED");
    }

    @Test
    void onlyAdminsReviewSellersAndProfilesArePrivate() throws Exception {
        String applicant = register(uniqueEmail("applicant"));
        String other = register(uniqueEmail("other"));
        long id = json(call(post("/api/v1/seller/profile"), applicant, application("Private Shop"))
                .andExpect(status().isCreated())).get("id").asLong();

        for (String token : List.of(applicant, other)) {
            call(get("/api/v1/admin/sellers"), token, null).andExpect(status().isForbidden());
            call(post("/api/v1/admin/sellers/" + id + "/approve"), token, null).andExpect(status().isForbidden());
            call(post("/api/v1/admin/sellers/" + id + "/reject"), token, "{\"reason\":\"No\"}")
                    .andExpect(status().isForbidden());
        }
        call(get("/api/v1/seller/profile"), other, null).andExpect(status().isNotFound());
        long otherId = json(call(post("/api/v1/seller/profile"), other, application("Other Shop"))
                .andExpect(status().isCreated())).get("id").asLong();
        call(get("/api/v1/seller/profile"), other, null).andExpect(jsonPath("$.id").value(otherId));
        call(get("/api/v1/seller/profile"), applicant, null).andExpect(jsonPath("$.id").value(id));

        for (MockHttpServletRequestBuilder anonymous : List.of(
                get("/api/v1/seller/profile"),
                post("/api/v1/seller/profile"),
                get("/api/v1/admin/sellers"),
                post("/api/v1/admin/sellers/" + id + "/approve"),
                post("/api/v1/admin/sellers/" + id + "/reject"))) {
            mockMvc.perform(anonymous).andExpect(status().isForbidden());
        }
        assertThat(sellerStatus(id)).isEqualTo("PENDING");
    }

    @Test
    void adminCannotDecideOnTheirOwnApplication() throws Exception {
        String admin = loginAdmin();
        long id = json(call(post("/api/v1/seller/profile"), admin, application("Admin Shop"))
                .andExpect(status().isCreated())).get("id").asLong();

        call(post("/api/v1/admin/sellers/" + id + "/approve"), admin, null).andExpect(status().isConflict());
        call(post("/api/v1/admin/sellers/" + id + "/reject"), admin, "{\"reason\":\"Mine\"}")
                .andExpect(status().isConflict());
        assertThat(sellerStatus(id)).isEqualTo("PENDING");
    }

    @Test
    void simultaneousApplicationsAndDecisionsEachHappenOnce() throws Exception {
        String admin = loginAdmin();
        String email = uniqueEmail("double");
        String seller = register(email);

        assertThat(runSimultaneously(List.of(
                () -> statusOf(post("/api/v1/seller/profile"), seller, application("Double Click")),
                () -> statusOf(post("/api/v1/seller/profile"), seller, application("Double Click"))
        ))).containsExactlyInAnyOrder(201, 409);

        Long id = jdbcTemplate.queryForObject(
                "SELECT s.id FROM seller_profiles s JOIN users u ON u.id = s.user_id WHERE u.email = ?",
                Long.class, email);
        List<Integer> decisions = runSimultaneously(List.of(
                () -> statusOf(post("/api/v1/admin/sellers/" + id + "/approve"), admin, null),
                () -> statusOf(post("/api/v1/admin/sellers/" + id + "/reject"), admin, "{\"reason\":\"No\"}")
        ));
        assertThat(decisions).containsExactlyInAnyOrder(200, 409);
        // The saved status and the audit log must both match the request that won.
        String winner = decisions.get(0) == 200 ? "APPROVED" : "REJECTED";
        assertThat(sellerStatus(id)).isEqualTo(winner);
        assertThat(jdbcTemplate.queryForList(
                "SELECT action FROM admin_audit_logs WHERE entity_type = 'SELLER_PROFILE' AND entity_id = ?",
                String.class, id)).containsExactly("SELLER_" + winner);
    }

    @Test
    void databaseEnforcesListingRulesOnItsOwn() throws Exception {
        String seller = register(uniqueEmail("schema"));
        long sellerId = json(call(post("/api/v1/seller/profile"), seller, application("Schema Shop"))
                .andExpect(status().isCreated())).get("id").asLong();
        long otherSellerId = json(call(post("/api/v1/seller/profile"), register(uniqueEmail("schema2")),
                application("Other Schema Shop")).andExpect(status().isCreated())).get("id").asLong();
        String imei = String.format("%015d", UUID.randomUUID().getMostSignificantBits() >>> 16);

        insertListing(sellerId, "PHONE", imei, "ACTIVE");
        insertListing(sellerId, "PHONE", imei, "PAUSED");
        insertListing(sellerId, "LAPTOP", null, "ACTIVE");
        insertListing(sellerId, "LAPTOP", null, "ACTIVE");

        assertRejectedBy("uk_listings_active_imei", () -> insertListing(otherSellerId, "PHONE", imei, "ACTIVE"));
        assertRejectedBy("chk_listings_device_imei", () -> insertListing(sellerId, "PHONE", null, "PAUSED"));
        assertRejectedBy("chk_listings_device_imei", () -> insertListing(sellerId, "LAPTOP", imei, "PAUSED"));
        assertRejectedBy("chk_listings_imei_format", () -> insertListing(sellerId, "PHONE", "12345 ", "PAUSED"));
        assertRejectedBy("chk_listings_status", () -> insertListing(sellerId, "PHONE", imei, "ACTVE"));

        Long listingId = jdbcTemplate.queryForObject(
                "SELECT MIN(id) FROM listings WHERE seller_id = ?", Long.class, sellerId);
        int limit = 2 * 1024 * 1024;
        insertPhoto(listingId, 4, "image/png", limit, limit);
        assertRejectedBy("uk_listing_photos_slot", () -> insertPhoto(listingId, 4, "image/png", 1, 1));
        assertRejectedBy("chk_listing_photos_slot", () -> insertPhoto(listingId, 5, "image/png", 1, 1));
        assertRejectedBy("chk_listing_photos_slot", () -> insertPhoto(listingId, -1, "image/png", 1, 1));
        assertRejectedBy("chk_listing_photos_type", () -> insertPhoto(listingId, 0, "image/svg+xml", 1, 1));
        assertRejectedBy("chk_listing_photos_size", () -> insertPhoto(listingId, 0, "image/png", limit + 1, limit + 1));
        assertRejectedBy("chk_listing_photos_size", () -> insertPhoto(listingId, 0, "image/png", 1, 2));
    }

    private void assertRejectedBy(String constraint, ThrowingCallable insert) {
        assertThatThrownBy(insert).isInstanceOf(DataAccessException.class).hasMessageContaining(constraint);
    }

    private void insertListing(long sellerId, String deviceType, String imei, String status) {
        jdbcTemplate.update("""
                INSERT INTO listings (seller_id, device_type, title, brand, model, description,
                                      item_condition, storage_gb, battery_health, imei, price_lkr, status)
                VALUES (?, ?, 'Test device', 'Brand', 'Model', 'Test', 'GOOD', 128, NULL, ?, 50000, ?)
                """, sellerId, deviceType, imei, status);
    }

    private void insertPhoto(long listingId, int slot, String contentType, int byteSize, int actualBytes) {
        jdbcTemplate.update("""
                INSERT INTO listing_photos (listing_id, slot, content_type, byte_size, data)
                VALUES (?, ?, ?, ?, ?)
                """, listingId, slot, contentType, byteSize, new byte[actualBytes]);
    }

    private String sellerStatus(long id) {
        return jdbcTemplate.queryForObject("SELECT status FROM seller_profiles WHERE id = ?", String.class, id);
    }

    private String application(String displayName) {
        return "{\"displayName\":\"" + displayName + "\",\"district\":\"GALLE\","
                + "\"phone\":\"0700000000\",\"bio\":\"Made-up seller for tests\"}";
    }

    private ResultActions call(MockHttpServletRequestBuilder request, String token, String body) throws Exception {
        request.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(body);
        }
        return mockMvc.perform(request);
    }

    private int statusOf(MockHttpServletRequestBuilder request, String token, String body) throws Exception {
        return call(request, token, body).andReturn().getResponse().getStatus();
    }

    private JsonNode json(ResultActions result) throws Exception {
        return objectMapper.readTree(result.andReturn().getResponse().getContentAsString());
    }

    private String register(String email) throws Exception {
        return json(mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fullName\":\"Test Person\",\"email\":\"" + email
                                + "\",\"password\":\"StrongPass123!\"}"))
                .andExpect(status().isCreated())).get("token").asString();
    }

    private String loginAdmin() throws Exception {
        return json(mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"admin@devopsstore.local\",\"password\":\"AdminTestPass123!\"}"))
                .andExpect(status().isOk())).get("token").asString();
    }

    private String uniqueEmail(String prefix) {
        return prefix + "-" + UUID.randomUUID().toString().substring(0, 8) + "@devopsstore.local";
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
}
