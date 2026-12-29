package com.devops.store.deal;

import java.math.BigDecimal;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/** Moves no real money. Every refund succeeds at once. */
@Component
public class FakePaymentGateway implements PaymentGateway {

    private static final Logger log = LoggerFactory.getLogger(FakePaymentGateway.class);

    @Override
    public void refund(String gatewayReference, BigDecimal amountLkr) {
        log.info("Pretend refund of LKR {} for payment {}", amountLkr, gatewayReference);
    }
}
