package com.devops.store;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;

import com.devops.store.deal.DealJobs;
import com.devops.store.deal.DealService;
import com.devops.store.ledger.Ledger;
import com.devops.store.ledger.LedgerDtos;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.JsonNode;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Buying, against real MySQL. After every test the ledger must balance and match the payments and deals. */
class DealFlowIT extends MarketplaceTestSupport {

    private static final String SHIPMENT = "{\"carrier\":\"Test Courier\",\"trackingNumber\":\"TC-1234\"}";
    private static final String NOTE = "{\"note\":\"The screen is cracked in one corner\"}";

    @Autowired
    private TestClock clock;

    @Autowired
    private DealJobs jobs;

    @Autowired
    private DealService dealService;

    @Autowired
    private Ledger ledger;

    @AfterEach
    void theBooksAddUp() {
        clock.reset();
        LedgerDtos.TrialBalance books = ledger.trialBalance();
        assertThat(books.balanced()).isTrue();

        // The ledger must agree with the payments and deals, which are saved separately.
        BigDecimal notRefunded = sum("SELECT SUM(amount_lkr) FROM deal_payments WHERE status <> 'REFUNDED'");
        BigDecimal completed = sum("SELECT SUM(price_lkr) FROM deals WHERE status = 'COMPLETED'");
        BigDecimal commission = sum("SELECT SUM(commission_lkr) FROM deals WHERE status = 'COMPLETED'");
        assertThat(balanceOf(books, "DUE_FROM_GATEWAY")).isEqualByComparingTo(notRefunded);
        assertThat(balanceOf(books, "HELD_FOR_BUYERS")).isEqualByComparingTo(notRefunded.subtract(completed));
        assertThat(balanceOf(books, "COMMISSION")).isEqualByComparingTo(commission);
        assertThat(balanceOf(books, "OWED_TO_SELLERS")).isEqualByComparingTo(completed.subtract(commission));
    }

    @Test
    void theMoneyIsHeldUntilTheBuyerAccepts() throws Exception {
        Sale sale = sale("100000");
        String deal = "/api/v1/deals/" + sale.dealId;

        // Reserved: hidden from everyone else, and the seller sees no personal details yet.
        mockMvc.perform(get("/api/v1/listings/" + sale.listingId)).andExpect(status().isNotFound());
        call(get(deal), sale.seller, null)
                .andExpect(jsonPath("$.summary.status").value("RESERVED"))
                .andExpect(jsonPath("$.summary.actions").isEmpty())
                .andExpect(jsonPath("$.buyerName").isEmpty())
                .andExpect(jsonPath("$.deliveryAddress").isEmpty())
                .andExpect(jsonPath("$.sellerReceivesLkr").value(95000));
        call(get(deal), sale.buyer, null)
                .andExpect(jsonPath("$.deliveryAddress").value("12 Made-up Road, Galle"))
                .andExpect(jsonPath("$.commissionLkr").isEmpty());

        call(post(deal + "/pay"), sale.buyer, null).andExpect(jsonPath("$.summary.status").value("FUNDED"));
        call(get(deal), sale.seller, null)
                .andExpect(jsonPath("$.buyerName").value("Test Person"))
                .andExpect(jsonPath("$.deliveryAddress").value("12 Made-up Road, Galle"));
        assertThat(owedTo(sale.seller)).isZero();

        call(post(deal + "/ship"), sale.seller, SHIPMENT)
                .andExpect(jsonPath("$.summary.status").value("SHIPPED"))
                .andExpect(jsonPath("$.trackingNumber").value("TC-1234"));
        call(post(deal + "/confirm-delivery"), sale.buyer, null)
                .andExpect(jsonPath("$.summary.status").value("DELIVERED"));
        assertThat(owedTo(sale.seller)).isZero();

        call(post(deal + "/accept"), sale.buyer, null)
                .andExpect(jsonPath("$.summary.status").value("COMPLETED"))
                .andExpect(jsonPath("$.summary.actions").isEmpty())
                .andExpect(jsonPath("$.history.length()").value(5));
        assertThat(owedTo(sale.seller)).isEqualByComparingTo("95000");
        call(get("/api/v1/seller/listings/" + sale.listingId), sale.seller, null)
                .andExpect(jsonPath("$.saleState").value("SOLD"));
        // The phone belongs to someone else now, so its IMEI can be listed again.
        call(post("/api/v1/seller/listings"), approvedSeller("newowner"), phone("Bought here", sale.imei, "70000"))
                .andExpect(status().isCreated());
    }

    @Test
    void twentyBuyersRacingForOneItemMakeOneDeal() throws Exception {
        String seller = approvedSeller("race");
        long listingId = list(seller, uniqueImei(), "50000");
        List<Callable<Integer>> attempts = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            String buyer = register(uniqueEmail("racer"));
            attempts.add(() -> buy(buyer, listingId, "50000", UUID.randomUUID().toString())
                    .andReturn().getResponse().getStatus());
        }

        List<Integer> results = runSimultaneously(attempts);

        assertThat(results).filteredOn(code -> code == 201).hasSize(1);
        assertThat(results).filteredOn(code -> code == 409).hasSize(19);
        assertThat(count("SELECT COUNT(*) FROM deals WHERE listing_id = ?", listingId)).isEqualTo(1);
    }

    @Test
    void doubleClicksBuyAndPayOnlyOnce() throws Exception {
        long listingId = list(approvedSeller("double"), uniqueImei(), "50000");
        String buyer = register(uniqueEmail("clicker"));
        String key = UUID.randomUUID().toString();
        Callable<Integer> buy = () -> buy(buyer, listingId, "50000", key).andReturn().getResponse().getStatus();

        assertThat(runSimultaneously(List.of(buy, buy))).containsExactly(201, 201);
        assertThat(count("SELECT COUNT(*) FROM deals WHERE listing_id = ?", listingId)).isEqualTo(1);
        long dealId = json(buy(buyer, listingId, "50000", key)).get("summary").get("id").asLong();

        Callable<Integer> pay = () -> statusOf(post("/api/v1/deals/" + dealId + "/pay"), buyer, null);
        assertThat(runSimultaneously(List.of(pay, pay))).containsExactlyInAnyOrder(200, 409);
        assertThat(count("SELECT COUNT(*) FROM deal_payments WHERE deal_id = ?", dealId)).isEqualTo(1);

        long another = list(approvedSeller("another"), uniqueImei(), "50000");
        buy(buyer, another, "50000", key).andExpect(status().isConflict());
        buy(buyer, another, "50000", "short").andExpect(status().isBadRequest());
    }

    @Test
    void aBuyerCannotChangeThePriceBuyTheirOwnItemOrBlockManyItems() throws Exception {
        String seller = approvedSeller("limits");
        long listingId = list(seller, uniqueImei(), "50000");
        String buyer = register(uniqueEmail("limits"));

        buy(buyer, listingId, "1", UUID.randomUUID().toString()).andExpect(status().isConflict());
        buy(seller, listingId, "50000", UUID.randomUUID().toString()).andExpect(status().isConflict());
        buy(buyer, 999_999_999L, "50000", UUID.randomUUID().toString()).andExpect(status().isNotFound());
        call(post("/api/v1/seller/listings/" + listingId + "/pause"), seller, null).andExpect(status().isOk());
        buy(buyer, listingId, "50000", UUID.randomUUID().toString()).andExpect(status().isNotFound());

        for (int i = 0; i < 3; i++) {
            buy(buyer, list(seller, uniqueImei(), "50000"), "50000", UUID.randomUUID().toString())
                    .andExpect(status().isCreated());
        }
        buy(buyer, list(seller, uniqueImei(), "50000"), "50000", UUID.randomUUID().toString())
                .andExpect(status().isConflict());
    }

    @Test
    void anUnpaidItemGoesBackOnSaleAndALatePaymentIsRefunded() throws Exception {
        Sale sale = sale("80000");
        clock.jumpForward(Duration.ofMinutes(29));
        jobs.run();
        assertThat(statusOfDeal(sale.dealId)).isEqualTo("RESERVED");
        clock.jumpForward(Duration.ofMinutes(1));
        // Too late, even before the timer has noticed.
        call(post("/api/v1/deals/" + sale.dealId + "/pay"), sale.buyer, null).andExpect(status().isConflict());
        jobs.run();
        assertThat(statusOfDeal(sale.dealId)).isEqualTo("EXPIRED");
        mockMvc.perform(get("/api/v1/listings/" + sale.listingId)).andExpect(status().isOk());

        String second = register(uniqueEmail("second"));
        long secondDeal = json(buy(second, sale.listingId, "80000", UUID.randomUUID().toString())
                .andExpect(status().isCreated())).get("summary").get("id").asLong();
        call(post("/api/v1/deals/" + secondDeal + "/pay"), second, null).andExpect(status().isOk());

        String reference = "late-" + UUID.randomUUID();
        dealService.paymentReceived(sale.dealId, reference, new BigDecimal("80000"));
        dealService.paymentReceived(sale.dealId, reference, new BigDecimal("80000"));
        assertThat(paymentStatuses(sale.dealId)).containsExactly("REFUND_PENDING");
        jobs.run();

        assertThat(paymentStatuses(sale.dealId)).containsExactly("REFUNDED");
        assertThat(statusOfDeal(sale.dealId)).isEqualTo("EXPIRED");
        assertThat(statusOfDeal(secondDeal)).isEqualTo("FUNDED");
    }

    @Test
    void aSecondPaymentIsRefundedAndAWrongAmountIsRefused() throws Exception {
        Sale sale = sale("60000");
        assertThatThrownBy(() -> dealService.paymentReceived(sale.dealId, "wrong-" + sale.dealId, BigDecimal.ONE))
                .hasMessageContaining("does not match");
        assertThat(statusOfDeal(sale.dealId)).isEqualTo("RESERVED");

        dealService.paymentReceived(sale.dealId, "first-" + sale.dealId, new BigDecimal("60000"));
        dealService.paymentReceived(sale.dealId, "second-" + sale.dealId, new BigDecimal("60000.00"));
        jobs.run();

        assertThat(paymentStatuses(sale.dealId)).containsExactly("RECEIVED", "REFUNDED");
        assertThat(statusOfDeal(sale.dealId)).isEqualTo("FUNDED");
    }

    @Test
    void anItemThatIsNeverSentIsRefunded() throws Exception {
        Sale sale = paidSale("70000");
        clock.jumpForward(Duration.ofDays(3).minusMinutes(1));
        jobs.run();
        assertThat(statusOfDeal(sale.dealId)).isEqualTo("FUNDED");
        clock.jumpForward(Duration.ofMinutes(1));
        jobs.run();

        assertThat(statusOfDeal(sale.dealId)).isEqualTo("REFUNDED");
        assertThat(paymentStatuses(sale.dealId)).containsExactly("REFUNDED");
        // Off sale until the seller decides, and then they can sell it again.
        mockMvc.perform(get("/api/v1/listings/" + sale.listingId)).andExpect(status().isNotFound());
        call(post("/api/v1/seller/listings/" + sale.listingId + "/resume"), sale.seller, null)
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/listings/" + sale.listingId)).andExpect(status().isOk());

        // Confirming the same refund again changes nothing.
        long entries = ledgerEntries();
        dealService.refundConfirmed(jdbcTemplate.queryForObject(
                "SELECT id FROM deal_payments WHERE deal_id = ?", Long.class, sale.dealId));
        assertThat(ledgerEntries()).isEqualTo(entries);
    }

    @Test
    void anUnconfirmedDeliveryGoesToAModeratorAndNeverToTheSeller() throws Exception {
        Sale sale = shippedSale("70000");
        clock.jumpForward(Duration.ofDays(14).minusMinutes(1));
        jobs.run();
        assertThat(statusOfDeal(sale.dealId)).isEqualTo("SHIPPED");
        clock.jumpForward(Duration.ofMinutes(1));
        jobs.run();
        assertThat(statusOfDeal(sale.dealId)).isEqualTo("DISPUTED");
        assertThat(owedTo(sale.seller)).isZero();

        Sale other = shippedSale("70000");
        call(post("/api/v1/deals/" + other.dealId + "/report-delivered"), other.seller,
                "{\"note\":\"The courier says it was signed for\"}")
                .andExpect(jsonPath("$.summary.status").value("DISPUTED"));
        assertThat(owedTo(other.seller)).isZero();
    }

    @Test
    void theMoneyIsReleasedWhenTheTimeToCheckEnds() throws Exception {
        Sale sale = deliveredSale("70000");
        clock.jumpForward(Duration.ofDays(3).minusMinutes(1));
        jobs.run();
        assertThat(statusOfDeal(sale.dealId)).isEqualTo("DELIVERED");
        clock.jumpForward(Duration.ofMinutes(1));
        jobs.run();
        jobs.run();
        assertThat(statusOfDeal(sale.dealId)).isEqualTo("COMPLETED");
        assertThat(owedTo(sale.seller)).isEqualByComparingTo("66500");
    }

    @Test
    void aComplaintAtTheMomentOfReleaseHasOneWinner() throws Exception {
        Sale sale = deliveredSale("70000");
        clock.jumpForward(Duration.ofDays(3));

        List<Integer> results = runSimultaneously(List.of(
                () -> statusOf(post("/api/v1/deals/" + sale.dealId + "/report-problem"), sale.buyer, NOTE),
                () -> {
                    jobs.run();
                    return 0;
                }));

        boolean complaintWon = results.get(0) == 200;
        assertThat(results.get(0)).isIn(200, 409);
        assertThat(statusOfDeal(sale.dealId)).isEqualTo(complaintWon ? "DISPUTED" : "COMPLETED");
        assertThat(owedTo(sale.seller)).isEqualByComparingTo(complaintWon ? "0" : "66500");
    }

    @Test
    void sendingAndCancellingAtTheSameMomentHasOneWinner() throws Exception {
        Sale sale = paidSale("70000");
        List<Integer> results = runSimultaneously(List.of(
                () -> statusOf(post("/api/v1/deals/" + sale.dealId + "/ship"), sale.seller, SHIPMENT),
                () -> statusOf(post("/api/v1/deals/" + sale.dealId + "/cancel"), sale.buyer, null)));
        assertThat(results).containsExactlyInAnyOrder(200, 409);
        assertThat(statusOfDeal(sale.dealId)).isEqualTo(results.get(0) == 200 ? "SHIPPED" : "REFUND_PENDING");
    }

    @Test
    void moderatorsSettleDisputesButNeverTheirOwn() throws Exception {
        String moderator = login("moderator@devopsstore.local", "ModeratorTestPass123!");
        Sale refunded = disputedSale("70000");
        String dispute = "/api/v1/moderation/deals/" + refunded.dealId;

        call(get("/api/v1/moderation/deals").param("size", "50"), moderator, null)
                .andExpect(jsonPath("$.items[?(@.id == " + refunded.dealId + ")].status").value("DISPUTED"));
        call(get(dispute), moderator, null)
                .andExpect(jsonPath("$.buyerName").value("Test Person"))
                .andExpect(jsonPath("$.deliveryAddress").isEmpty())
                .andExpect(jsonPath("$.history[4].note").value("The screen is cracked in one corner"));
        call(post(dispute + "/refund"), moderator, "{\"note\":\"The photos show the damage\"}")
                .andExpect(jsonPath("$.summary.status").value("REFUND_PENDING"));
        call(post(dispute + "/release"), moderator, NOTE).andExpect(status().isConflict());
        // Private again once it is settled.
        call(get(dispute), moderator, null).andExpect(status().isNotFound());
        jobs.run();
        assertThat(statusOfDeal(refunded.dealId)).isEqualTo("REFUNDED");
        assertThat(owedTo(refunded.seller)).isZero();

        Sale released = disputedSale("70000");
        call(post("/api/v1/moderation/deals/" + released.dealId + "/release"), loginAdmin(),
                "{\"note\":\"The listing described the crack\"}")
                .andExpect(jsonPath("$.summary.status").value("COMPLETED"));
        assertThat(owedTo(released.seller)).isEqualByComparingTo("66500");
        assertThat(jdbcTemplate.queryForList(
                "SELECT action FROM admin_audit_logs WHERE entity_type = 'DEAL' AND entity_id IN (?, ?) ORDER BY id",
                String.class, refunded.dealId, released.dealId)).containsExactly("DEAL_REFUND", "DEAL_RELEASE");

        // A moderator who is the buyer cannot decide in their own favour.
        String seller = approvedSeller("modseller");
        long listingId = list(seller, uniqueImei(), "40000");
        long own = json(buy(moderator, listingId, "40000", UUID.randomUUID().toString())
                .andExpect(status().isCreated())).get("summary").get("id").asLong();
        call(post("/api/v1/deals/" + own + "/pay"), moderator, null).andExpect(status().isOk());
        call(post("/api/v1/deals/" + own + "/ship"), seller, SHIPMENT).andExpect(status().isOk());
        call(post("/api/v1/deals/" + own + "/report-problem"), moderator, NOTE).andExpect(status().isOk());
        call(post("/api/v1/moderation/deals/" + own + "/refund"), moderator, NOTE).andExpect(status().isConflict());
        assertThat(statusOfDeal(own)).isEqualTo("DISPUTED");
    }

    @Test
    void outsidersCannotSeeOrTouchADeal() throws Exception {
        Sale sale = shippedSale("70000");
        String deal = "/api/v1/deals/" + sale.dealId;
        List<MockHttpServletRequestBuilder> anonymous = List.of(
                get(deal), get("/api/v1/deals"), post("/api/v1/deals"), post(deal + "/accept"),
                get("/api/v1/moderation/deals"), get("/api/v1/admin/ledger"), get("/api/v1/seller/balance"));
        for (MockHttpServletRequestBuilder request : anonymous) {
            mockMvc.perform(request).andExpect(status().isForbidden());
        }

        // Admins have no special access here either.
        for (String outsider : List.of(register(uniqueEmail("outsider")), approvedSeller("rival"), loginAdmin())) {
            call(get(deal), outsider, null).andExpect(status().isNotFound());
            call(post(deal + "/confirm-delivery"), outsider, null).andExpect(status().isNotFound());
            call(post(deal + "/accept"), outsider, null).andExpect(status().isNotFound());
            call(post(deal + "/cancel"), outsider, null).andExpect(status().isNotFound());
            call(post(deal + "/report-problem"), outsider, NOTE).andExpect(status().isNotFound());
            call(post(deal + "/ship"), outsider, SHIPMENT).andExpect(status().isNotFound());
        }
        for (String person : List.of(sale.buyer, sale.seller)) {
            call(get("/api/v1/moderation/deals"), person, null).andExpect(status().isForbidden());
            call(post("/api/v1/moderation/deals/" + sale.dealId + "/refund"), person, NOTE)
                    .andExpect(status().isForbidden());
            call(get("/api/v1/admin/ledger"), person, null).andExpect(status().isForbidden());
        }

        // The seller cannot act as the buyer, or the buyer as the seller.
        call(post(deal + "/confirm-delivery"), sale.seller, null).andExpect(status().isConflict());
        call(post(deal + "/accept"), sale.seller, null).andExpect(status().isConflict());
        call(post(deal + "/report-delivered"), sale.buyer, NOTE).andExpect(status().isConflict());
        assertThat(statusOfDeal(sale.dealId)).isEqualTo("SHIPPED");
        call(get("/api/v1/admin/ledger"), loginAdmin(), null).andExpect(jsonPath("$.balanced").value(true));
    }

    @Test
    void theListingCannotChangeWhileSomeoneIsBuyingIt() throws Exception {
        String seller = approvedSeller("frozen");
        String imei = uniqueImei();
        long listingId = list(seller, imei, "50000");
        uploadPhoto(listingId, seller, photo()).andExpect(status().isCreated());
        String buyer = register(uniqueEmail("frozen"));
        JsonNode deal = json(buy(buyer, listingId, "50000", UUID.randomUUID().toString())).get("summary");
        String listing = "/api/v1/seller/listings/" + listingId;
        long photoId = deal.get("photoIds").get(0).asLong();

        call(put(listing), seller, phone("Swapped after sale", imei, "50000")).andExpect(status().isConflict());
        call(post(listing + "/pause"), seller, null).andExpect(status().isConflict());
        uploadPhoto(listingId, seller, photo()).andExpect(status().isConflict());

        // The public photo is hidden, but the buyer still sees what they are buying, and strangers do not.
        mockMvc.perform(get("/api/v1/listings/" + listingId + "/photos/" + photoId)).andExpect(status().isNotFound());
        String dealPhoto = "/api/v1/deals/" + deal.get("id").asLong() + "/photos/" + photoId;
        call(get(dealPhoto), buyer, null).andExpect(status().isOk());
        call(get(dealPhoto), register(uniqueEmail("peeker")), null).andExpect(status().isNotFound());
        call(get("/api/v1/deals").param("role", "SELLER"), seller, null)
                .andExpect(jsonPath("$.totalElements").value(1));
        call(get("/api/v1/deals"), seller, null).andExpect(jsonPath("$.totalElements").value(0));
        call(get("/api/v1/deals").param("role", "SYSTEM"), buyer, null).andExpect(status().isBadRequest());

        call(post("/api/v1/deals/" + deal.get("id").asLong() + "/cancel"), buyer, null)
                .andExpect(jsonPath("$.summary.status").value("EXPIRED"));
        call(put(listing), seller, phone("Changed again", imei, "45000")).andExpect(status().isOk());
    }

    @Test
    void theDatabaseItselfRefusesASecondDealAndARepeatedPosting() throws Exception {
        Sale sale = paidSale("70000");
        assertThatThrownBy(() -> jdbcTemplate.update("""
                INSERT INTO deals (listing_id, buyer_id, seller_id, idempotency_key, status, title, price_lkr,
                                   commission_lkr, delivery_address)
                SELECT listing_id, buyer_id, seller_id, 'another-key', 'RESERVED', title, price_lkr,
                       commission_lkr, delivery_address
                FROM deals WHERE id = ?""", sale.dealId))
                .isInstanceOf(DataAccessException.class).hasMessageContaining("uk_deals_held_listing");
        assertThatThrownBy(() -> jdbcTemplate.update("""
                INSERT INTO ledger_transactions (business_key, deal_id, created_at)
                SELECT business_key, deal_id, created_at FROM ledger_transactions WHERE deal_id = ?""", sale.dealId))
                .isInstanceOf(DataAccessException.class).hasMessageContaining("uk_ledger_transactions_key");
    }

    private record Sale(String seller, String buyer, String imei, long listingId, long dealId) {}

    private Sale sale(String price) throws Exception {
        String seller = approvedSeller("seller");
        String buyer = register(uniqueEmail("buyer"));
        String imei = uniqueImei();
        long listingId = list(seller, imei, price);
        long dealId = json(buy(buyer, listingId, price, UUID.randomUUID().toString())
                .andExpect(status().isCreated())).get("summary").get("id").asLong();
        return new Sale(seller, buyer, imei, listingId, dealId);
    }

    private Sale paidSale(String price) throws Exception {
        Sale sale = sale(price);
        call(post("/api/v1/deals/" + sale.dealId + "/pay"), sale.buyer, null).andExpect(status().isOk());
        return sale;
    }

    private Sale shippedSale(String price) throws Exception {
        Sale sale = paidSale(price);
        call(post("/api/v1/deals/" + sale.dealId + "/ship"), sale.seller, SHIPMENT).andExpect(status().isOk());
        return sale;
    }

    private Sale deliveredSale(String price) throws Exception {
        Sale sale = shippedSale(price);
        call(post("/api/v1/deals/" + sale.dealId + "/confirm-delivery"), sale.buyer, null).andExpect(status().isOk());
        return sale;
    }

    private Sale disputedSale(String price) throws Exception {
        Sale sale = deliveredSale(price);
        call(post("/api/v1/deals/" + sale.dealId + "/report-problem"), sale.buyer, NOTE).andExpect(status().isOk());
        return sale;
    }

    private long list(String seller, String imei, String price) throws Exception {
        return json(call(post("/api/v1/seller/listings"), seller, phone("For sale", imei, price))
                .andExpect(status().isCreated())).get("id").asLong();
    }

    private ResultActions buy(String buyer, long listingId, String price, String key) throws Exception {
        return call(post("/api/v1/deals").header("Idempotency-Key", key), buyer,
                "{\"listingId\":" + listingId + ",\"expectedPriceLkr\":" + price
                        + ",\"deliveryAddress\":\"12 Made-up Road, Galle\"}");
    }

    private BigDecimal owedTo(String seller) throws Exception {
        return json(call(get("/api/v1/seller/balance"), seller, null).andExpect(status().isOk()))
                .get("owedLkr").decimalValue();
    }

    private String statusOfDeal(long id) {
        return jdbcTemplate.queryForObject("SELECT status FROM deals WHERE id = ?", String.class, id);
    }

    private List<String> paymentStatuses(long dealId) {
        return jdbcTemplate.queryForList(
                "SELECT status FROM deal_payments WHERE deal_id = ? ORDER BY id", String.class, dealId);
    }

    private long count(String sql, long value) {
        return jdbcTemplate.queryForObject(sql, Long.class, value);
    }

    private long ledgerEntries() {
        return jdbcTemplate.queryForObject("SELECT COUNT(*) FROM ledger_entries", Long.class);
    }

    private BigDecimal sum(String sql) {
        BigDecimal total = jdbcTemplate.queryForObject(sql, BigDecimal.class);
        return total == null ? BigDecimal.ZERO : total;
    }

    private static BigDecimal balanceOf(LedgerDtos.TrialBalance books, String code) {
        return books.accounts().stream()
                .filter(account -> account.code().equals(code))
                .findFirst().orElseThrow().balanceLkr();
    }
}
