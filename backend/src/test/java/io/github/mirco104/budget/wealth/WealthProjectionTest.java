package io.github.mirco104.budget.wealth;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.mirco104.budget.wealth.WealthProjection.Year;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;

/** R66: wealth S and savings plan W per month, V = S + W, real terms and the two goals. */
class WealthProjectionTest {

    private static BigDecimal b(String value) {
        return new BigDecimal(value);
    }

    @Test
    void withoutReturnStartPlusRates() {
        List<Year> years = WealthProjection.years(b("10000"), b("0"), b("100"), b("0"), 2, false);

        assertThat(years).hasSize(3);
        assertThat(years.get(0).total()).isEqualByComparingTo("10000.00");
        assertThat(years.get(1).wealth()).isEqualByComparingTo("10000.00");
        assertThat(years.get(1).plan()).isEqualByComparingTo("1200.00");
        assertThat(years.get(2).total()).isEqualByComparingTo("12400.00");
        // Section 28 (mockup): paid in is the start plus every rate, the rest of the total is the growth
        assertThat(years.get(0).paid()).isEqualByComparingTo("10000.00");
        assertThat(years.get(2).paid()).isEqualByComparingTo("12400.00");
    }

    @Test
    void aReturnGrowsMonthlyToTheYearRate() {
        List<Year> years = WealthProjection.years(b("10000"), b("6"), b("0"), b("0"), 1, false);

        assertThat(years.get(1).wealth()).isEqualByComparingTo("10600.00");
        assertThat(years.get(1).paid()).isEqualByComparingTo("10000.00");
    }

    @Test
    void inTodaysMoneyOneYearIsDividedBy102() {
        List<Year> years = WealthProjection.years(b("10200"), b("0"), b("0"), b("0"), 1, true);

        assertThat(years.get(1).total()).isEqualByComparingTo("10000.00");
    }

    @Test
    void theGoalYearsAndTheWealthNeeded() {
        List<Year> years = WealthProjection.years(b("0"), null, b("1000"), b("0"), 10, false);

        assertThat(WealthProjection.firstYear(years, b("30000"))).isEqualTo(3);
        assertThat(WealthProjection.firstYear(years, b("1000000"))).isNull();
        // 500 a month at 4 % needs 150.000
        assertThat(WealthProjection.needed(b("500"), b("4"))).isEqualByComparingTo("150000.00");
        assertThat(WealthProjection.needed(b("500"), b("0"))).isNull();
    }
}
