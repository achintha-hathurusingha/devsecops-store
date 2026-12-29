package com.devops.store.deal;

import java.util.Set;

/** What a person can do to a deal. {@link #allowed} is the only place that decides who may do it, and when. */
public enum DealAction {
    PAY,
    CANCEL,
    SHIP,
    CONFIRM_DELIVERY,
    REPORT_DELIVERED,
    ACCEPT,
    REPORT_PROBLEM,
    RELEASE,
    REFUND;

    public static Set<DealAction> allowed(DealStatus status, DealParty party) {
        return switch (party) {
            case BUYER -> switch (status) {
                case RESERVED -> Set.of(PAY, CANCEL);
                case FUNDED -> Set.of(CANCEL);
                case SHIPPED -> Set.of(CONFIRM_DELIVERY, REPORT_PROBLEM);
                case DELIVERED -> Set.of(ACCEPT, REPORT_PROBLEM);
                case DISPUTED -> Set.of(ACCEPT);
                default -> Set.of();
            };
            case SELLER -> switch (status) {
                case FUNDED -> Set.of(SHIP, CANCEL);
                case SHIPPED -> Set.of(REPORT_DELIVERED);
                default -> Set.of();
            };
            case MODERATOR -> status == DealStatus.DISPUTED ? Set.of(RELEASE, REFUND) : Set.of();
            case SYSTEM -> Set.of();
        };
    }
}
