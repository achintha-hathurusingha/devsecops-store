package com.devops.store.ledger;

import java.math.BigDecimal;

/** One line of a transaction. The seller is set only for money owed to a seller. */
public record LedgerEntry(LedgerAccount account, Side side, BigDecimal amountLkr, Long sellerId) {

    public enum Side {
        DEBIT,
        CREDIT
    }

    public static LedgerEntry debit(LedgerAccount account, BigDecimal amountLkr) {
        return new LedgerEntry(account, Side.DEBIT, amountLkr, null);
    }

    public static LedgerEntry credit(LedgerAccount account, BigDecimal amountLkr) {
        return new LedgerEntry(account, Side.CREDIT, amountLkr, null);
    }

    public static LedgerEntry creditSeller(Long sellerId, BigDecimal amountLkr) {
        return new LedgerEntry(LedgerAccount.OWED_TO_SELLERS, Side.CREDIT, amountLkr, sellerId);
    }
}
