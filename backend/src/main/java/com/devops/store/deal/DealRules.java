package com.devops.store.deal;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** The commission and time limits, which can be changed in the settings without changing the code. */
@Component
public class DealRules {

    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    private final BigDecimal commissionPercent;
    private final Duration timeToPay;
    private final Duration timeToShip;
    private final Duration timeToConfirm;
    private final Duration timeToInspect;
    private final int maxUnpaidPerBuyer;

    public DealRules(
            @Value("${app.deals.commission-percent:5}") BigDecimal commissionPercent,
            @Value("${app.deals.time-to-pay:30m}") Duration timeToPay,
            @Value("${app.deals.time-to-ship:3d}") Duration timeToShip,
            @Value("${app.deals.time-to-confirm:14d}") Duration timeToConfirm,
            @Value("${app.deals.time-to-inspect:3d}") Duration timeToInspect,
            @Value("${app.deals.max-unpaid-per-buyer:3}") int maxUnpaidPerBuyer
    ) {
        if (commissionPercent.signum() < 0 || commissionPercent.compareTo(HUNDRED) >= 0) {
            throw new IllegalArgumentException("app.deals.commission-percent must be from 0 to below 100");
        }
        this.commissionPercent = commissionPercent;
        this.timeToPay = timeToPay;
        this.timeToShip = timeToShip;
        this.timeToConfirm = timeToConfirm;
        this.timeToInspect = timeToInspect;
        this.maxUnpaidPerBuyer = maxUnpaidPerBuyer;
    }

    /** Rounded down to a whole cent, so rounding always favours the seller. */
    public BigDecimal commissionOn(BigDecimal priceLkr) {
        return priceLkr.multiply(commissionPercent).divide(HUNDRED, 2, RoundingMode.DOWN);
    }

    /** How long a deal may stay in a status before the timer moves it on, or null when it waits for a person. */
    public Duration timeLimit(DealStatus status) {
        return switch (status) {
            case RESERVED -> timeToPay;
            case FUNDED -> timeToShip;
            case SHIPPED -> timeToConfirm;
            case DELIVERED -> timeToInspect;
            default -> null;
        };
    }

    public int maxUnpaidPerBuyer() {
        return maxUnpaidPerBuyer;
    }
}
