package com.devops.store.ledger;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Clock;
import java.util.List;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * The only source of truth for money. It can add transactions and read them, and has no way to change or
 * delete one. A mistake is fixed by posting the reverse.
 */
@Component
public class Ledger {

    private final JdbcClient jdbcClient;
    private final Clock clock;

    public Ledger(JdbcClient jdbcClient, Clock clock) {
        this.jdbcClient = jdbcClient;
        this.clock = clock;
    }

    /**
     * Adds a balanced transaction. The caller must already be in a database transaction, so the money and
     * the deal status are saved together or not at all. Posting the same key twice fails.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void post(String businessKey, Long dealId, LedgerEntry... entries) {
        requireBalanced(businessKey, entries);
        GeneratedKeyHolder transactionId = new GeneratedKeyHolder();
        jdbcClient.sql("""
                        INSERT INTO ledger_transactions (business_key, deal_id, created_at)
                        VALUES (:key, :dealId, :now)
                        """)
                .param("key", businessKey)
                .param("dealId", dealId)
                .param("now", Timestamp.from(clock.instant()))
                .update(transactionId, "id");
        for (LedgerEntry entry : entries) {
            jdbcClient.sql("""
                            INSERT INTO ledger_entries (transaction_id, account_code, seller_id, side, amount_lkr)
                            VALUES (:transactionId, :account, :sellerId, :side, :amount)
                            """)
                    .param("transactionId", transactionId.getKeyAs(Number.class).longValue())
                    .param("account", entry.account().name())
                    .param("sellerId", entry.sellerId())
                    .param("side", entry.side().name())
                    .param("amount", entry.amountLkr())
                    .update();
        }
    }

    static void requireBalanced(String businessKey, LedgerEntry... entries) {
        BigDecimal difference = BigDecimal.ZERO;
        for (LedgerEntry entry : entries) {
            if (entry.amountLkr().signum() <= 0) {
                throw new IllegalArgumentException("Ledger amounts must be above zero: " + businessKey);
            }
            difference = entry.side() == LedgerEntry.Side.DEBIT
                    ? difference.add(entry.amountLkr())
                    : difference.subtract(entry.amountLkr());
        }
        if (entries.length < 2 || difference.signum() != 0) {
            throw new IllegalArgumentException("Ledger transaction does not balance: " + businessKey);
        }
    }

    @Transactional(readOnly = true)
    public BigDecimal owedToSeller(Long sellerId) {
        return jdbcClient.sql("""
                        SELECT COALESCE(SUM(CASE side WHEN 'CREDIT' THEN amount_lkr ELSE -amount_lkr END), 0)
                        FROM ledger_entries
                        WHERE account_code = 'OWED_TO_SELLERS' AND seller_id = :sellerId
                        """)
                .param("sellerId", sellerId)
                .query(BigDecimal.class)
                .single();
    }

    @Transactional(readOnly = true)
    public LedgerDtos.TrialBalance trialBalance() {
        List<LedgerDtos.AccountBalance> accounts = jdbcClient.sql("""
                        SELECT a.code, a.name,
                               COALESCE(SUM(CASE WHEN e.side = a.normal_side THEN e.amount_lkr ELSE -e.amount_lkr END), 0)
                                   AS balance
                        FROM ledger_accounts a
                        LEFT JOIN ledger_entries e ON e.account_code = a.code
                        GROUP BY a.code, a.name
                        ORDER BY a.code
                        """)
                .query((row, number) -> new LedgerDtos.AccountBalance(
                        row.getString("code"), row.getString("name"), row.getBigDecimal("balance")))
                .list();
        BigDecimal debits = total(LedgerEntry.Side.DEBIT);
        BigDecimal credits = total(LedgerEntry.Side.CREDIT);
        // Checked one by one too, because two wrong transactions could cancel each other out in the totals.
        long unbalanced = jdbcClient.sql("""
                        SELECT COUNT(*) FROM (
                            SELECT t.id FROM ledger_transactions t
                            LEFT JOIN ledger_entries e ON e.transaction_id = t.id
                            GROUP BY t.id
                            HAVING COUNT(e.id) < 2
                                OR SUM(CASE e.side WHEN 'DEBIT' THEN e.amount_lkr ELSE -e.amount_lkr END) <> 0
                        ) AS wrong
                        """)
                .query(Long.class)
                .single();
        return new LedgerDtos.TrialBalance(
                accounts, debits, credits, unbalanced, unbalanced == 0 && debits.compareTo(credits) == 0);
    }

    private BigDecimal total(LedgerEntry.Side side) {
        return jdbcClient.sql("SELECT COALESCE(SUM(amount_lkr), 0) FROM ledger_entries WHERE side = :side")
                .param("side", side.name())
                .query(BigDecimal.class)
                .single();
    }
}
