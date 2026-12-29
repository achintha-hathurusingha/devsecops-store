package com.devops.store.deal;

import java.math.BigDecimal;
import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Money that arrived for a deal. Late and repeated payments are kept here too, until they have gone back. */
@Entity
@Table(name = "deal_payments")
public class DealPayment {

    public enum Status {
        RECEIVED,
        REFUND_PENDING,
        REFUNDED
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "deal_id", nullable = false, updatable = false)
    private Long dealId;

    @Column(name = "gateway_reference", nullable = false, updatable = false, length = 100)
    private String gatewayReference;

    @Column(name = "amount_lkr", nullable = false, updatable = false, precision = 12, scale = 2)
    private BigDecimal amountLkr;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.RECEIVED;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "refunded_at")
    private Instant refundedAt;

    protected DealPayment() {}

    DealPayment(Long dealId, String gatewayReference, BigDecimal amountLkr, Instant now) {
        this.dealId = dealId;
        this.gatewayReference = gatewayReference;
        this.amountLkr = amountLkr;
        this.createdAt = now;
    }

    void startRefund() {
        this.status = Status.REFUND_PENDING;
    }

    void refunded(Instant now) {
        this.status = Status.REFUNDED;
        this.refundedAt = now;
    }

    public Long getId() { return id; }
    public String getGatewayReference() { return gatewayReference; }
    public BigDecimal getAmountLkr() { return amountLkr; }
    public Status getStatus() { return status; }
}
