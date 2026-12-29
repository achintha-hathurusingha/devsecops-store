package com.devops.store.deal;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

import com.devops.store.auth.User;
import com.devops.store.listing.Listing;
import com.devops.store.seller.SellerProfile;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

@Entity
@Table(name = "deals")
public class Deal {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "listing_id", nullable = false, updatable = false)
    private Listing listing;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "buyer_id", nullable = false, updatable = false)
    private User buyer;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "seller_id", nullable = false, updatable = false)
    private SellerProfile seller;

    @Column(name = "idempotency_key", nullable = false, updatable = false, length = 64)
    private String idempotencyKey;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private DealStatus status;

    @Column(nullable = false, updatable = false, length = 120)
    private String title;

    @Column(name = "price_lkr", nullable = false, updatable = false, precision = 12, scale = 2)
    private BigDecimal priceLkr;

    @Column(name = "commission_lkr", nullable = false, updatable = false, precision = 12, scale = 2)
    private BigDecimal commissionLkr;

    @Column(name = "delivery_address", nullable = false, updatable = false, length = 500)
    private String deliveryAddress;

    @Column(length = 80)
    private String carrier;

    @Column(name = "tracking_number", length = 80)
    private String trackingNumber;

    @Column(name = "deadline_at")
    private Instant deadlineAt;

    @Version
    @Column(nullable = false)
    private Long version = 0L;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Deal() {}

    Deal(Listing listing, User buyer, String idempotencyKey, String deliveryAddress, DealRules rules, Instant now) {
        this.listing = listing;
        this.buyer = buyer;
        this.seller = listing.getSeller();
        this.idempotencyKey = idempotencyKey;
        this.title = listing.getTitle();
        this.priceLkr = listing.getPriceLkr();
        this.commissionLkr = rules.commissionOn(listing.getPriceLkr());
        this.deliveryAddress = deliveryAddress;
        this.createdAt = now;
        enter(DealStatus.RESERVED, rules, now);
    }

    void moveTo(DealStatus next, DealRules rules, Instant now) {
        if (!status.canMoveTo(next)) {
            throw new IllegalStateException("Deal " + id + " cannot move from " + status + " to " + next);
        }
        enter(next, rules, now);
    }

    private void enter(DealStatus next, DealRules rules, Instant now) {
        Duration limit = rules.timeLimit(next);
        this.status = next;
        // The database keeps whole seconds and would round up, so a deadline could end later than promised.
        this.deadlineAt = limit == null ? null : now.plus(limit).truncatedTo(ChronoUnit.SECONDS);
        this.updatedAt = now;
    }

    void ship(String carrier, String trackingNumber) {
        this.carrier = carrier;
        this.trackingNumber = trackingNumber;
    }

    boolean isOverdue(Instant now) {
        return deadlineAt != null && !deadlineAt.isAfter(now);
    }

    public BigDecimal sellerReceivesLkr() {
        return priceLkr.subtract(commissionLkr);
    }

    public Long getId() { return id; }
    public Listing getListing() { return listing; }
    public User getBuyer() { return buyer; }
    public SellerProfile getSeller() { return seller; }
    public DealStatus getStatus() { return status; }
    public String getTitle() { return title; }
    public BigDecimal getPriceLkr() { return priceLkr; }
    public BigDecimal getCommissionLkr() { return commissionLkr; }
    public String getDeliveryAddress() { return deliveryAddress; }
    public String getCarrier() { return carrier; }
    public String getTrackingNumber() { return trackingNumber; }
    public Instant getDeadlineAt() { return deadlineAt; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
