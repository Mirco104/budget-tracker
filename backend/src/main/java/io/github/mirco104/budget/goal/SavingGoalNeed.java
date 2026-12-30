package io.github.mirco104.budget.goal;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;

/** R98 (section 31): what a saving goal needs per month to be reached in time. No Spring dependencies. */
public final class SavingGoalNeed {

    private SavingGoalNeed() {
    }

    /**
     * (target − amount at the end of the month) ÷ months from the month to the target date, rounded up to whole euro;
     * null without a target or date, when it is reached or when the date is over.
     */
    public static BigDecimal monthly(BigDecimal target, BigDecimal atMonthEnd, LocalDate targetDate, YearMonth month) {
        if (target == null || targetDate == null || target.compareTo(atMonthEnd) <= 0) {
            return null;
        }
        long months = ChronoUnit.MONTHS.between(month, YearMonth.from(targetDate));
        return months <= 0 ? null : target.subtract(atMonthEnd).divide(BigDecimal.valueOf(months), 0, RoundingMode.CEILING)
                .setScale(2);
    }
}
