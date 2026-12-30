package io.github.mirco104.budget.wealth;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.List;

/**
 * R66, F8: the suggested return of an asset in percent per year: the average per year over up to 10 years of prices,
 * capped at 15 %; under 3 years of prices (and for real assets) 5 %. history is the uncapped average (null without).
 */
public record HistoricReturn(BigDecimal rate, BigDecimal history, boolean capped, boolean fallback) {

    public static final BigDecimal CAP = new BigDecimal("15.00");
    public static final BigDecimal DEFAULT = new BigDecimal("5.00");
    private static final MathContext MC = MathContext.DECIMAL128;

    public static HistoricReturn fallbackRate() {
        return new HistoricReturn(DEFAULT, null, false, true);
    }

    public static HistoricReturn suggest(List<Valuation.Price> prices, LocalDate today) {
        LocalDate from = today.minusYears(10);
        List<Valuation.Price> sorted = prices.stream().filter(p -> !p.date().isAfter(today))
                .sorted(Comparator.comparing(Valuation.Price::date)).toList();
        if (sorted.isEmpty()) {
            return fallbackRate();
        }
        // The price at the start: the last one on or before ten years ago, else the first one
        Valuation.Price start = sorted.get(0);
        for (Valuation.Price p : sorted) {
            if (!p.date().isAfter(from)) {
                start = p;
            }
        }
        LocalDate startDay = start.date().isBefore(from) ? from : start.date();
        Valuation.Price end = sorted.get(sorted.size() - 1);
        BigDecimal years = BigDecimal.valueOf(ChronoUnit.DAYS.between(startDay, end.date()))
                .divide(new BigDecimal("365.25"), MC);
        if (years.compareTo(BigDecimal.valueOf(3)) < 0 || start.price().signum() <= 0) {
            return fallbackRate();
        }
        BigDecimal growth = end.price().divide(start.price(), MC);
        BigDecimal rate = DecimalPower.pow(growth, BigDecimal.ONE.divide(years, MC)).subtract(BigDecimal.ONE);
        BigDecimal history = rate.multiply(BigDecimal.valueOf(100)).setScale(2, RoundingMode.HALF_UP);
        boolean capped = history.compareTo(CAP) > 0;
        return new HistoricReturn(capped ? CAP : history, history, capped, false);
    }
}
