package com.devops.store.deal;

import java.math.BigDecimal;
import java.time.Clock;

import com.devops.store.ledger.Ledger;
import com.devops.store.ledger.LedgerAccount;
import com.devops.store.ledger.LedgerEntry;
import org.springframework.stereotype.Component;

/** Turns what happens to a deal into payments and ledger entries. Callers hold the lock on the deal. */
@Component
class DealMoney {

    private final Ledger ledger;
    private final DealPaymentRepository paymentRepository;
    private final Clock clock;

    DealMoney(Ledger ledger, DealPaymentRepository paymentRepository, Clock clock) {
        this.ledger = ledger;
        this.paymentRepository = paymentRepository;
        this.clock = clock;
    }

    DealPayment receive(Deal deal, String gatewayReference, BigDecimal amountLkr) {
        DealPayment payment = paymentRepository.save(
                new DealPayment(deal.getId(), gatewayReference, amountLkr, clock.instant()));
        ledger.post("payment:" + payment.getId() + ":received", deal.getId(),
                LedgerEntry.debit(LedgerAccount.DUE_FROM_GATEWAY, amountLkr),
                LedgerEntry.credit(LedgerAccount.HELD_FOR_BUYERS, amountLkr));
        return payment;
    }

    void release(Deal deal) {
        LedgerEntry held = LedgerEntry.debit(LedgerAccount.HELD_FOR_BUYERS, deal.getPriceLkr());
        LedgerEntry owed = LedgerEntry.creditSeller(deal.getSeller().getId(), deal.sellerReceivesLkr());
        String key = "deal:" + deal.getId() + ":release";
        if (deal.getCommissionLkr().signum() == 0) {
            ledger.post(key, deal.getId(), held, owed);
        } else {
            ledger.post(key, deal.getId(), held, owed,
                    LedgerEntry.credit(LedgerAccount.COMMISSION, deal.getCommissionLkr()));
        }
    }

    /** Only marks the payment. The money stays held in the ledger until the provider has sent it back. */
    void startRefund(Deal deal) {
        paymentRepository.findByDealIdAndStatus(deal.getId(), DealPayment.Status.RECEIVED)
                .forEach(DealPayment::startRefund);
    }

    /** Returns false if this refund was already recorded. */
    boolean recordRefund(Deal deal, Long paymentId) {
        DealPayment payment = paymentRepository.findById(paymentId).orElseThrow();
        if (payment.getStatus() != DealPayment.Status.REFUND_PENDING) {
            return false;
        }
        payment.refunded(clock.instant());
        ledger.post("payment:" + paymentId + ":refunded", deal.getId(),
                LedgerEntry.debit(LedgerAccount.HELD_FOR_BUYERS, payment.getAmountLkr()),
                LedgerEntry.credit(LedgerAccount.DUE_FROM_GATEWAY, payment.getAmountLkr()));
        return true;
    }

    boolean hasPendingRefund(Deal deal) {
        return !paymentRepository.findByDealIdAndStatus(deal.getId(), DealPayment.Status.REFUND_PENDING).isEmpty();
    }

    Long dealIdOf(Long paymentId) {
        return paymentRepository.findDealId(paymentId).orElseThrow();
    }

    boolean alreadyReceived(String gatewayReference) {
        return paymentRepository.existsByGatewayReference(gatewayReference);
    }
}
