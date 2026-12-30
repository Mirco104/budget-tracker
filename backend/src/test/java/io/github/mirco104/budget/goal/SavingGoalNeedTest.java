package io.github.mirco104.budget.goal;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import org.junit.jupiter.api.Test;

/** R98 (section 31): "Monatlich erforderlich". */
class SavingGoalNeedTest {

    private static final YearMonth DECEMBER = YearMonth.of(2026, 12);

    @Test
    void theRestIsSpreadOverTheMonthsRoundedUpToWholeEuro() {
        assertThat(need("25000", "2150", "2029-12-31")).isEqualByComparingTo("635");
        assertThat(need("1800", "900", "2027-07-31")).isEqualByComparingTo("129");
        assertThat(need("1800", "1799.99", "2027-01-31")).isEqualByComparingTo("1");
    }

    @Test
    void nothingIsNeededWithoutTargetDateOrRest() {
        assertThat(SavingGoalNeed.monthly(null, new BigDecimal("5"), LocalDate.of(2027, 1, 1), DECEMBER)).isNull();
        assertThat(SavingGoalNeed.monthly(new BigDecimal("5"), BigDecimal.ZERO, null, DECEMBER)).isNull();
        assertThat(need("1800", "1800", "2027-07-31")).isNull();
        // The date is over
        assertThat(need("1800", "900", "2026-12-31")).isNull();
    }

    private static BigDecimal need(String target, String amount, String date) {
        return SavingGoalNeed.monthly(new BigDecimal(target), new BigDecimal(amount), LocalDate.parse(date), DECEMBER);
    }
}
