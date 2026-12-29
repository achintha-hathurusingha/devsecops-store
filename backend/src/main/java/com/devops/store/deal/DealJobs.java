package com.devops.store.deal;

import java.time.Clock;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Pageable;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Moves deals on when their time is up, and sends refunds. Two servers can run this at once: each deal is
 * locked and checked again before it changes. One failure does not stop the rest, and is tried again next time.
 */
@Component
public class DealJobs {

    private static final Logger log = LoggerFactory.getLogger(DealJobs.class);
    private static final Pageable BATCH = Pageable.ofSize(100);

    private final DealService dealService;
    private final DealRepository dealRepository;
    private final DealPaymentRepository paymentRepository;
    private final PaymentGateway gateway;
    private final Clock clock;

    public DealJobs(
            DealService dealService,
            DealRepository dealRepository,
            DealPaymentRepository paymentRepository,
            PaymentGateway gateway,
            Clock clock
    ) {
        this.dealService = dealService;
        this.dealRepository = dealRepository;
        this.paymentRepository = paymentRepository;
        this.gateway = gateway;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${app.deals.jobs-delay:30s}")
    public void run() {
        for (Long id : dealRepository.findOverdueIds(clock.instant(), BATCH)) {
            attempt("move on deal " + id, () -> dealService.timeOut(id));
        }
        for (DealPayment payment : paymentRepository.findByStatusOrderById(DealPayment.Status.REFUND_PENDING, BATCH)) {
            attempt("refund payment " + payment.getId(), () -> {
                // Outside any database transaction, so a slow provider cannot hold a lock.
                gateway.refund(payment.getGatewayReference(), payment.getAmountLkr());
                dealService.refundConfirmed(payment.getId());
            });
        }
    }

    private static void attempt(String what, Runnable work) {
        try {
            work.run();
        } catch (RuntimeException ex) {
            log.error("Could not {}; it will be tried again", what, ex);
        }
    }
}
