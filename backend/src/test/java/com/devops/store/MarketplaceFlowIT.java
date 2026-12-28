package com.devops.store;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;

import javax.imageio.ImageIO;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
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
    void sellerManagesTheirOwnListing() throws Exception {
        String seller = approvedSeller("owner");
        String imei = uniqueImei();

        long id = json(call(post("/api/v1/seller/listings"), seller, phone("Galaxy S23", imei, "185000.50"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.imei").value(imei))).get("id").asLong();
        call(put("/api/v1/seller/listings/" + id), seller, phone("Galaxy S23 Ultra", imei, "170000"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("Galaxy S23 Ultra"));
        call(post("/api/v1/seller/listings/" + id + "/pause"), seller, null)
                .andExpect(jsonPath("$.status").value("PAUSED"));
        call(post("/api/v1/seller/listings/" + id + "/resume"), seller, null)
                .andExpect(jsonPath("$.status").value("ACTIVE"));
        call(get("/api/v1/seller/listings"), seller, null)
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.items[0].priceLkr").value(170000));

        call(post("/api/v1/seller/listings"), seller, phone("Typing mistake", "490154203237519", "1000"))
                .andExpect(status().isBadRequest());
        call(post("/api/v1/seller/listings"), seller, phone("    a    ", uniqueImei(), "0"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.title").exists())
                .andExpect(jsonPath("$.fieldErrors.priceLkr").exists());
    }

    @Test
    void buyersSeeThePriceWhenNewUntilTheSellerRemovesIt() throws Exception {
        String seller = approvedSeller("saving");
        String imei = uniqueImei();
        String plain = phone("Saving test", imei, "90000");
        String withNewPrice = plain.replace("\"priceLkr\":90000", "\"priceLkr\":90000,\"newPriceLkr\":150000.50");
        long id = json(call(post("/api/v1/seller/listings"), seller, withNewPrice)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.newPriceLkr").value(150000.50))).get("id").asLong();
        mockMvc.perform(get("/api/v1/listings/" + id)).andExpect(jsonPath("$.newPriceLkr").value(150000.50));

        call(put("/api/v1/seller/listings/" + id), seller, withNewPrice.replace("150000.50", "90000"))
                .andExpect(status().isBadRequest());
        call(put("/api/v1/seller/listings/" + id), seller, withNewPrice.replace("150000.50", "0"))
                .andExpect(jsonPath("$.fieldErrors.newPriceLkr").exists());
        call(put("/api/v1/seller/listings/" + id), seller, plain).andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/listings/" + id)).andExpect(jsonPath("$.newPriceLkr").isEmpty());
    }

    @Test
    void nobodyElseCanSeeOrChangeAListing() throws Exception {
        String owner = approvedSeller("victim");
        String otherSeller = approvedSeller("attacker");
        String imei = uniqueImei();
        long id = json(call(post("/api/v1/seller/listings"), owner, phone("Not yours", imei, "90000"))
                .andExpect(status().isCreated())).get("id").asLong();
        String change = phone("Hijacked", uniqueImei(), "1");

        // Another approved seller is told it does not exist, which gives nothing away.
        call(get("/api/v1/seller/listings/" + id), otherSeller, null).andExpect(status().isNotFound());
        call(put("/api/v1/seller/listings/" + id), otherSeller, change).andExpect(status().isNotFound());
        call(post("/api/v1/seller/listings/" + id + "/pause"), otherSeller, null).andExpect(status().isNotFound());
        call(post("/api/v1/seller/listings/" + id + "/resume"), otherSeller, null).andExpect(status().isNotFound());
        call(get("/api/v1/seller/listings"), otherSeller, null).andExpect(jsonPath("$.totalElements").value(0));

        String pending = register(uniqueEmail("pending"));
        call(post("/api/v1/seller/profile"), pending, application("Not Approved")).andExpect(status().isCreated());
        for (String token : List.of(pending, register(uniqueEmail("buyer")), loginAdmin())) {
            call(get("/api/v1/seller/listings/" + id), token, null).andExpect(status().isForbidden());
            call(post("/api/v1/seller/listings"), token, change).andExpect(status().isForbidden());
            call(put("/api/v1/seller/listings/" + id), token, change).andExpect(status().isForbidden());
            call(post("/api/v1/seller/listings/" + id + "/pause"), token, null).andExpect(status().isForbidden());
        }
        mockMvc.perform(put("/api/v1/seller/listings/" + id)
                .contentType(MediaType.APPLICATION_JSON).content(change)).andExpect(status().isForbidden());

        call(get("/api/v1/seller/listings/" + id), owner, null)
                .andExpect(jsonPath("$.title").value("Not yours"))
                .andExpect(jsonPath("$.imei").value(imei))
                .andExpect(jsonPath("$.status").value("ACTIVE"));
    }

    @Test
    void onePhoneCannotBeInTwoActiveListings() throws Exception {
        String first = approvedSeller("first");
        String second = approvedSeller("second");
        String imei = uniqueImei();
        Logger rootLogger = (Logger) LoggerFactory.getLogger(Logger.ROOT_LOGGER_NAME);
        ListAppender<ILoggingEvent> logs = new ListAppender<>();
        logs.start();
        rootLogger.addAppender(logs);

        List<Integer> created = runSimultaneously(List.of(
                () -> statusOf(post("/api/v1/seller/listings"), first, phone("Same phone", imei, "50000")),
                () -> statusOf(post("/api/v1/seller/listings"), second, phone("Same phone", imei, "50000"))));
        assertThat(created).containsExactlyInAnyOrder(201, 409);
        String winner = created.get(0) == 201 ? first : second;
        String loser = created.get(0) == 201 ? second : first;
        long id = json(call(get("/api/v1/seller/listings"), winner, null)).get("items").get(0).get("id").asLong();

        // Pausing frees the IMEI, and the paused listing cannot come back while the phone is listed elsewhere.
        call(post("/api/v1/seller/listings/" + id + "/pause"), winner, null).andExpect(status().isOk());
        call(post("/api/v1/seller/listings"), loser, phone("Same phone", imei, "50000"))
                .andExpect(status().isCreated());
        MvcResult blocked = call(post("/api/v1/seller/listings/" + id + "/resume"), winner, null)
                .andExpect(status().isConflict()).andReturn();
        assertThat(blocked.getResponse().getContentAsString()).doesNotContain(imei);
        call(get("/api/v1/seller/listings/" + id), winner, null).andExpect(jsonPath("$.status").value("PAUSED"));

        rootLogger.detachAppender(logs);
        assertThat(List.copyOf(logs.list)).extracting(ILoggingEvent::getFormattedMessage)
                .noneMatch(message -> message.contains(imei));
    }

    @Test
    void buyersFindActiveListingsButNeverTheImei() throws Exception {
        String seller = approvedSeller("shop");
        String tag = "T" + UUID.randomUUID().toString().substring(0, 8);
        String imei = uniqueImei();
        long phoneId = json(call(post("/api/v1/seller/listings"), seller, phone(tag + " 100% phone", imei, "90000"))
                .andExpect(status().isCreated())).get("id").asLong();
        long dearerId = json(call(post("/api/v1/seller/listings"), seller, phone(tag + " other", uniqueImei(), "95000"))
                .andExpect(status().isCreated())).get("id").asLong();

        // A guest finds both, cheapest first, and a second user sees the details.
        MvcResult found = mockMvc.perform(get("/api/v1/listings").param("q", "samsung s23 " + tag.toLowerCase())
                        .param("sort", "price_asc"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.items[0].id").value(phoneId))
                .andExpect(jsonPath("$.items[1].id").value(dearerId))
                .andExpect(jsonPath("$.items[0].sellerDistrict").value("GALLE"))
                .andReturn();
        MvcResult details = call(get("/api/v1/listings/" + phoneId), register(uniqueEmail("buyer")), null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sellerName").value("Shop shop"))
                .andReturn();
        for (MvcResult result : List.of(found, details)) {
            assertThat(result.getResponse().getContentAsString())
                    .doesNotContain(imei).doesNotContainIgnoringCase("imei").doesNotContain("0700000000");
        }

        assertThat(countFound(tag, "deviceType", "PHONE", "condition", "GOOD", "district", "GALLE",
                "minPrice", "90000", "maxPrice", "90000", "minStorage", "256")).isEqualTo(1);
        assertThat(countFound(tag, "deviceType", "LAPTOP")).isZero();
        assertThat(countFound(tag, "condition", "FAIR")).isZero();
        assertThat(countFound(tag, "district", "KANDY")).isZero();
        assertThat(countFound(tag, "minPrice", "95000.01")).isZero();
        assertThat(countFound(tag, "maxPrice", "89999.99")).isZero();
        assertThat(countFound(tag, "minStorage", "257")).isZero();
        assertThat(countFound(tag + " 100%")).isEqualTo(1);
        assertThat(countFound(tag + "%other")).isZero();
        assertThat(countFound(tag, "size", "1", "page", "1")).isEqualTo(2);

        call(post("/api/v1/seller/listings/" + phoneId + "/pause"), seller, null).andExpect(status().isOk());
        assertThat(countFound(tag)).isEqualTo(1);
        mockMvc.perform(get("/api/v1/listings/" + phoneId)).andExpect(status().isNotFound());
        // Nothing revokes an approval yet, so change it directly to prove search checks it.
        jdbcTemplate.update("""
                UPDATE seller_profiles SET status = 'REJECTED'
                WHERE id = (SELECT seller_id FROM listings WHERE id = ?)""", phoneId);
        assertThat(countFound(tag)).isZero();
        mockMvc.perform(get("/api/v1/listings/" + dearerId)).andExpect(status().isNotFound());
    }

    @Test
    void photosBelongToTheListingAndDisappearWithIt() throws Exception {
        String owner = approvedSeller("photos");
        String other = approvedSeller("photothief");
        long id = json(call(post("/api/v1/seller/listings"), owner, phone("With photos", uniqueImei(), "80000"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.photoIds").isEmpty())).get("id").asLong();
        String mine = "/api/v1/seller/listings/" + id;

        // Six uploads at the same moment fill the five places exactly.
        List<Callable<Integer>> uploads = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            uploads.add(() -> uploadPhoto(id, owner, photo()).andReturn().getResponse().getStatus());
        }
        assertThat(runSimultaneously(uploads)).containsExactlyInAnyOrder(201, 201, 201, 201, 201, 409);
        JsonNode photoIds = json(mockMvc.perform(get("/api/v1/listings/" + id))
                .andExpect(jsonPath("$.photoIds.length()").value(5))).get("photoIds");
        long cover = photoIds.get(0).asLong();
        call(get(mine), owner, null).andExpect(jsonPath("$.photoIds[0]").value(cover));
        call(get("/api/v1/seller/listings"), owner, null)
                .andExpect(jsonPath("$.items[0].photoIds.length()").value(5));

        String publicPhoto = "/api/v1/listings/" + id + "/photos/" + cover;
        MvcResult shown = mockMvc.perform(get(publicPhoto))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "image/jpeg"))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andReturn();
        assertThat(ImageIO.read(new ByteArrayInputStream(shown.getResponse().getContentAsByteArray())).getWidth())
                .isEqualTo(40);

        // Nobody else can add, see through the owner's address, or delete, even with a listing of their own.
        long othersListing = json(call(post("/api/v1/seller/listings"), other,
                phone("Other phone", uniqueImei(), "1000")).andExpect(status().isCreated())).get("id").asLong();
        uploadPhoto(id, other, photo()).andExpect(status().isNotFound());
        call(get(mine + "/photos/" + cover), other, null).andExpect(status().isNotFound());
        call(delete(mine + "/photos/" + cover), other, null).andExpect(status().isNotFound());
        call(delete("/api/v1/seller/listings/" + othersListing + "/photos/" + cover), other, null)
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/v1/listings/" + othersListing + "/photos/" + cover)).andExpect(status().isNotFound());
        call(delete(mine + "/photos/" + cover), register(uniqueEmail("buyer")), null).andExpect(status().isForbidden());

        call(delete(mine + "/photos/" + cover), owner, null).andExpect(jsonPath("$.photoIds.length()").value(4));
        mockMvc.perform(get(publicPhoto)).andExpect(status().isNotFound());
        uploadPhoto(id, owner, "<svg onload=alert(1)>".getBytes()).andExpect(status().isBadRequest());

        long remaining = photoIds.get(1).asLong();
        call(post(mine + "/pause"), owner, null).andExpect(jsonPath("$.photoIds.length()").value(4));
        mockMvc.perform(get("/api/v1/listings/" + id + "/photos/" + remaining)).andExpect(status().isNotFound());
        call(get(mine + "/photos/" + remaining), owner, null).andExpect(status().isOk());
    }

    @Test
    void badSearchValuesAreRejectedWithoutInternalDetails() throws Exception {
        for (String[] bad : List.of(
                new String[] {"deviceType", "TABLET"}, new String[] {"minPrice", "cheap"},
                new String[] {"page", "-1"}, new String[] {"size", "51"}, new String[] {"sort", "imei"},
                new String[] {"q", "x".repeat(101)})) {
            MvcResult result = mockMvc.perform(get("/api/v1/listings").param(bad[0], bad[1]))
                    .andExpect(status().isBadRequest()).andReturn();
            assertThat(result.getResponse().getContentAsString()).doesNotContain("com.devops", "java.");
        }
    }

    @Test
    void databaseEnforcesListingRulesOnItsOwn() throws Exception {
        String seller = register(uniqueEmail("schema"));
        long sellerId = json(call(post("/api/v1/seller/profile"), seller, application("Schema Shop"))
                .andExpect(status().isCreated())).get("id").asLong();
        long otherSellerId = json(call(post("/api/v1/seller/profile"), register(uniqueEmail("schema2")),
                application("Other Schema Shop")).andExpect(status().isCreated())).get("id").asLong();
        String imei = uniqueImei();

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

    private ResultActions uploadPhoto(long listingId, String token, byte[] content) throws Exception {
        return mockMvc.perform(multipart("/api/v1/seller/listings/" + listingId + "/photos")
                .file(new MockMultipartFile("file", "photo.png", "image/png", content))
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token));
    }

    private byte[] photo() throws Exception {
        ByteArrayOutputStream png = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(40, 30, BufferedImage.TYPE_INT_ARGB), "png", png);
        return png.toByteArray();
    }

    private int countFound(String text, String... filters) throws Exception {
        MockHttpServletRequestBuilder search = get("/api/v1/listings").param("q", text);
        for (int i = 0; i < filters.length; i += 2) {
            search.param(filters[i], filters[i + 1]);
        }
        return json(mockMvc.perform(search).andExpect(status().isOk())).get("totalElements").asInt();
    }

    private String approvedSeller(String prefix) throws Exception {
        String token = register(uniqueEmail(prefix));
        long id = json(call(post("/api/v1/seller/profile"), token, application("Shop " + prefix))
                .andExpect(status().isCreated())).get("id").asLong();
        call(post("/api/v1/admin/sellers/" + id + "/approve"), loginAdmin(), null).andExpect(status().isOk());
        return token;
    }

    /** Fourteen random digits plus the check digit that makes them a valid IMEI. */
    private String uniqueImei() {
        String digits = "35" + String.format("%012d", ThreadLocalRandom.current().nextLong(1_000_000_000_000L));
        int sum = 0;
        for (int i = 0; i < digits.length(); i++) {
            int digit = (digits.charAt(i) - '0') * (i % 2 == 1 ? 2 : 1);
            sum += digit / 10 + digit % 10;
        }
        return digits + (10 - sum % 10) % 10;
    }

    private String phone(String title, String imei, String price) {
        return "{\"deviceType\":\"PHONE\",\"title\":\"" + title + "\",\"brand\":\"Samsung\",\"model\":\"S23\","
                + "\"description\":\"Made-up listing for tests\",\"condition\":\"GOOD\",\"storageGb\":256,"
                + "\"batteryHealth\":91,\"imei\":\"" + imei + "\",\"priceLkr\":" + price + "}";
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
