package io.github.mirco104.budget.wealth;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.mirco104.budget.wealth.AllowanceEstimate.Bank;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

/** R67: the estimate per bank, replaced by the value from the broker, and the two hints. */
class AllowanceEstimateTest {

    private static BigDecimal b(String value) {
        return value == null ? null : new BigDecimal(value);
    }

    @Test
    void incomePlusGainsOfTheYear() {
        Bank bank = AllowanceEstimate.bank(null, "Bank A", b("500"), b("120"), b("80"), null, null);

        assertThat(bank.estimate()).isEqualByComparingTo("200.00");
        assertThat(bank.used()).isEqualByComparingTo("200.00");
        assertThat(bank.fromBroker()).isFalse();
        assertThat(bank.aboveOrder()).isFalse();
    }

    @Test
    void theValueFromTheBrokerReplacesTheEstimate() {
        Bank bank = AllowanceEstimate.bank(null, "Bank A", b("500"), b("120"), b("80"), b("530"), LocalDate.parse("2026-11-30"));

        assertThat(bank.used()).isEqualByComparingTo("530.00");
        assertThat(bank.fromBroker()).isTrue();
        assertThat(bank.aboveOrder()).isTrue();
    }

    @Test
    void aLossLowersTheEstimateButNotBelowZero() {
        assertThat(AllowanceEstimate.bank(null, "Bank A", null, b("20"), b("-100"), null, null).estimate())
                .isEqualByComparingTo("0.00");
    }

    @Test
    void ordersAboveTheAllowance() {
        List<Bank> banks = List.of(AllowanceEstimate.bank(null, "Bank A", b("600"), b("0"), b("0"), null, null),
                AllowanceEstimate.bank(null, "Bank B", b("500"), b("0"), b("0"), null, null));

        assertThat(AllowanceEstimate.orders(banks)).isEqualByComparingTo("1100.00");
        assertThat(AllowanceEstimate.aboveAllowance(banks, b("1000"))).isTrue();
        assertThat(AllowanceEstimate.aboveAllowance(banks, b("2000"))).isFalse();
    }
}
