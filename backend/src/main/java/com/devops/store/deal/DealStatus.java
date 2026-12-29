package com.devops.store.deal;

public enum DealStatus {
    RESERVED,
    EXPIRED,
    FUNDED,
    SHIPPED,
    DELIVERED,
    DISPUTED,
    COMPLETED,
    REFUND_PENDING,
    REFUNDED;

    public boolean canMoveTo(DealStatus next) {
        return switch (this) {
            case RESERVED -> next == FUNDED || next == EXPIRED;
            case FUNDED -> next == SHIPPED || next == REFUND_PENDING;
            case SHIPPED -> next == DELIVERED || next == DISPUTED;
            case DELIVERED -> next == COMPLETED || next == DISPUTED;
            case DISPUTED -> next == COMPLETED || next == REFUND_PENDING;
            case REFUND_PENDING -> next == REFUNDED;
            case EXPIRED, COMPLETED, REFUNDED -> false;
        };
    }
}
