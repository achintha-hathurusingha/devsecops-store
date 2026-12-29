package com.devops.store.deal;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.Arrays;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DealRulesTest {

    private static DealRules rules(String commissionPercent) {
        return new DealRules(new BigDecimal(commissionPercent), Duration.ofMinutes(30), Duration.ofDays(3),
                Duration.ofDays(14), Duration.ofDays(3), 3);
    }

    @ParameterizedTest
    @CsvSource({"5,100000,5000", "5,99999.99,4999.99", "2.75,1000,27.5", "0,5000,0", "5,0.10,0"})
    void commissionIsRoundedDownInTheSellersFavour(String percent, BigDecimal price, BigDecimal commission) {
        assertThat(rules(percent).commissionOn(price)).isEqualByComparingTo(commission);
    }

    @Test
    void anImpossibleCommissionStopsTheAppFromStarting() {
        assertThatThrownBy(() -> rules("100")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> rules("-1")).isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @EnumSource(DealStatus.class)
    void finishedDealsNeverMoveAndNobodyCanActOnThem(DealStatus status) {
        boolean canMove = Arrays.stream(DealStatus.values()).anyMatch(status::canMoveTo);
        boolean canAct = Arrays.stream(DealParty.values())
                .anyMatch(party -> !DealAction.allowed(status, party).isEmpty());
        switch (status) {
            case EXPIRED, COMPLETED, REFUNDED -> {
                assertThat(canMove).isFalse();
                assertThat(canAct).isFalse();
                assertThat(rules("5").timeLimit(status)).isNull();
            }
            // Only the payment provider can finish a refund.
            case REFUND_PENDING -> {
                assertThat(canMove).isTrue();
                assertThat(canAct).isFalse();
            }
            default -> {
                assertThat(canMove).isTrue();
                assertThat(canAct).isTrue();
            }
        }
    }

    @Test
    void theSellerCanNeverReleaseTheMoney() {
        for (DealStatus status : DealStatus.values()) {
            assertThat(DealAction.allowed(status, DealParty.SELLER))
                    .doesNotContain(DealAction.ACCEPT, DealAction.CONFIRM_DELIVERY, DealAction.RELEASE);
        }
    }
}
