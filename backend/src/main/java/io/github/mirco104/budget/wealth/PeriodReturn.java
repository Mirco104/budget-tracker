package io.github.mirco104.budget.wealth;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;

/**
 * R62: performance = value at the end − value at the start − Σ flows, where a flow is money paid in (+, a buy) or taken
 * out (−, a sale or paid income). Return = performance ÷ (start + Σ flow × share of the period left) (Modified Dietz),
 * in percent; from one year on also per year: (1 + return)^(12 / months) − 1. Null without capital or when the start is negative.
 */
public record PeriodReturn(BigDecimal performance, BigDecimal returnRate, BigDecimal perYear) {

    public record Flow(LocalDate date, BigDecimal amount) {
    }

    private static final MathContext MC = MathContext.DECIMAL64;

    public static PeriodReturn of(BigDecimal start, BigDecimal end, List<Flow> flows, LocalDate from, LocalDate to) {
        BigDecimal sum = flows.stream().map(Flow::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal performance = end.subtract(start).subtract(sum).setScale(2, RoundingMode.HALF_UP);
        long days = Math.max(1, ChronoUnit.DAYS.between(from, to));
        BigDecimal capital = start;
        for (Flow flow : flows) {
            long left = Math.max(0, Math.min(days, ChronoUnit.DAYS.between(flow.date(), to)));
            capital = capital.add(flow.amount().multiply(BigDecimal.valueOf(left)).divide(BigDecimal.valueOf(days), MC));
        }
        if (start.signum() < 0 || capital.signum() <= 0) {
            return new PeriodReturn(performance, null, null);
        }
        BigDecimal rate = performance.divide(capital, MC);
        long months = ChronoUnit.MONTHS.between(from, to);
        BigDecimal perYear = null;
        if (months >= 12) {
            BigDecimal exponent = BigDecimal.valueOf(12).divide(BigDecimal.valueOf(months), MC);
            BigDecimal growth = BigDecimal.ONE.add(rate);
            perYear = growth.signum() <= 0 ? null
                    : percent(DecimalPower.pow(growth, exponent).subtract(BigDecimal.ONE));
        }
        return new PeriodReturn(performance, percent(rate), perYear);
    }

    private static BigDecimal percent(BigDecimal ratio) {
        return ratio.multiply(BigDecimal.valueOf(100)).setScale(2, RoundingMode.HALF_UP);
    }
}
