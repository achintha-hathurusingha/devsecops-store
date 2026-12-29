package com.devops.store.ledger;

import java.math.BigDecimal;
import java.util.List;

public final class LedgerDtos {

    private LedgerDtos() {}

    public record AccountBalance(String code, String name, BigDecimal balanceLkr) {}

    /** A quick proof that the books add up. Every figure is worked out from the entries, never stored. */
    public record TrialBalance(
            List<AccountBalance> accounts,
            BigDecimal totalDebitsLkr,
            BigDecimal totalCreditsLkr,
            long unbalancedTransactions,
            boolean balanced
    ) {}
}
