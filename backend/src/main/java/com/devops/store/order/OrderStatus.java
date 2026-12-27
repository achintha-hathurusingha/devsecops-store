package com.devops.store.order;

public enum OrderStatus {
    PLACED,
    PAID,
    PROCESSING,
    SHIPPED,
    DELIVERED,
    CANCELLED;

    /**
     * Orders move forward only and can be cancelled until they ship. Keeping the current status is
     * allowed so a tracking number can be changed on its own.
     */
    public boolean canTransitionTo(OrderStatus next) {
        if (this == next) {
            return true;
        }
        return switch (this) {
            case PLACED -> next == PAID || next == CANCELLED;
            case PAID -> next == PROCESSING || next == SHIPPED || next == CANCELLED;
            case PROCESSING -> next == SHIPPED || next == CANCELLED;
            case SHIPPED -> next == DELIVERED;
            case DELIVERED, CANCELLED -> false;
        };
    }
}
