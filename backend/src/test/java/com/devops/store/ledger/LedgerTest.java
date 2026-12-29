package com.devops.store.ledger;

import java.math.BigDecimal;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LedgerTest {

    private static final BigDecimal HUNDRED = new BigDecimal("100.00");

    @Test
    void acceptsOnlyBalancedTransactionsWithRealAmounts() {
        LedgerEntry held = LedgerEntry.debit(LedgerAccount.HELD_FOR_BUYERS, HUNDRED);

        assertThatCode(() -> Ledger.requireBalanced("ok", held,
                LedgerEntry.creditSeller(1L, new BigDecimal("95")),
                LedgerEntry.credit(LedgerAccount.COMMISSION, new BigDecimal("5.00")))).doesNotThrowAnyException();
        assertThatThrownBy(() -> Ledger.requireBalanced("short", held,
                LedgerEntry.creditSeller(1L, new BigDecimal("94.99")),
                LedgerEntry.credit(LedgerAccount.COMMISSION, new BigDecimal("5"))))
                .hasMessageContaining("does not balance");
        assertThatThrownBy(() -> Ledger.requireBalanced("empty")).hasMessageContaining("does not balance");
        assertThatThrownBy(() -> Ledger.requireBalanced("negative", held,
                LedgerEntry.credit(LedgerAccount.COMMISSION, HUNDRED.negate()))).hasMessageContaining("above zero");
    }
}
