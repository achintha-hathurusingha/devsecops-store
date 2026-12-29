package com.devops.store.deal;

import java.math.BigDecimal;

/** The payment provider. A pretend one for now. Phase 3 adds the PayHere sandbox. */
public interface PaymentGateway {

    /**
     * Sends a payment back. It can be called again for the same payment if the app stopped before saving the
     * result, so an implementation must not refund twice.
     */
    void refund(String gatewayReference, BigDecimal amountLkr);
}
