package io.github.mirco104.budget.wealth;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;

/**
 * R66: an example forecast before tax, no advice. Wealth S and savings plan W are counted per month:
 * S = S × (1 + r)^(1/12), W = W × (1 + r_s)^(1/12) + rate, V = S + W. Without a return of the wealth (null) S stays
 * as it is. In today's money every value is divided by (1 + 2 %)^(months / 12). Rates in percent per year. Paid in
 * is the start plus every rate, each in the money of its month (section 28, Prognose).
 */
public final class WealthProjection {

    public static final BigDecimal INFLATION = new BigDecimal("2");
    public static final int MAX_YEARS = 50;

    public record Year(int year, BigDecimal wealth, BigDecimal plan, BigDecimal total, BigDecimal paid) {
    }

    private WealthProjection() {
    }

    public static List<Year> years(BigDecimal start, BigDecimal wealthRate, BigDecimal monthly, BigDecimal planRate,
            int years, boolean todaysMoney) {
        int count = Math.max(1, Math.min(MAX_YEARS, years));
        double growS = monthlyFactor(wealthRate);
        double growW = monthlyFactor(planRate);
        double inflation = monthlyFactor(INFLATION);
        double s = start.doubleValue();
        double w = 0;
        double rate = monthly.doubleValue();
        double deflator = 1;
        double paid = s;
        List<Year> result = new ArrayList<>();
        result.add(year(0, s, w, 1, paid));
        for (int month = 1; month <= count * 12; month++) {
            s = s * growS;
            w = w * growW + rate;
            deflator = deflator * inflation;
            paid = paid + (todaysMoney ? rate / deflator : rate);
            if (month % 12 == 0) {
                result.add(year(month / 12, s, w, todaysMoney ? deflator : 1, paid));
            }
        }
        return result;
    }

    /** The first year with V at or above the goal; null when none of the years reaches it. */
    public static Integer firstYear(List<Year> years, BigDecimal goal) {
        return years.stream().filter(y -> y.total().compareTo(goal) >= 0).map(Year::year).findFirst().orElse(null);
    }

    /** The wealth needed for an income per month: income × 12 ÷ r; null without a positive return. */
    public static BigDecimal needed(BigDecimal incomePerMonth, BigDecimal rate) {
        if (rate == null || rate.signum() <= 0) {
            return null;
        }
        return incomePerMonth.multiply(BigDecimal.valueOf(1200)).divide(rate, 2, RoundingMode.HALF_UP);
    }

    private static double monthlyFactor(BigDecimal percent) {
        return percent == null ? 1 : Math.pow(1 + percent.doubleValue() / 100, 1.0 / 12);
    }

    private static Year year(int year, double s, double w, double deflator, double paid) {
        BigDecimal wealth = money(s / deflator);
        BigDecimal plan = money(w / deflator);
        return new Year(year, wealth, plan, wealth.add(plan), money(paid));
    }

    private static BigDecimal money(double value) {
        return BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP);
    }
}
