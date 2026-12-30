package io.github.mirco104.budget.closing;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

/** P10: what is left of a month. */
class MonthClosingTest {

    // R92
    @Test
    void leftoverIsIncomeMinusExpensesSavingAndReservesPlusWhatTheyPaid() {
        assertThat(MonthClosing.leftover(new BigDecimal("3000"), new BigDecimal("2100.5"), new BigDecimal("300"),
                BigDecimal.ZERO, BigDecimal.ZERO)).isEqualByComparingTo("599.50");
        assertThat(MonthClosing.leftover(new BigDecimal("1000"), new BigDecimal("1200"), BigDecimal.ZERO,
                new BigDecimal("40"), new BigDecimal("500"))).isEqualByComparingTo("260.00");
    }
}
