package io.github.mirco104.budget.wealth.quote;

import io.github.mirco104.budget.wealth.Valuation.Price;
import java.math.BigDecimal;
import java.math.MathContext;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.TreeMap;

/**
 * Decision 128: the prices of a history (e.g. Kraken) that are stored for a coin. Daily prices of the last 720 days,
 * before them weekly prices back to ten years, only for days before the seam (the first price of the quote source,
 * else today). When the last price of the history is more than 10 % off today's price of the quote source, it is
 * probably another coin with the same symbol, and nothing is taken.
 */
public final class HistoryMerge {

    static final int DAILY_DAYS = 720;
    static final int YEARS = 10;
    private static final BigDecimal TOLERANCE = new BigDecimal("0.10");

    private HistoryMerge() {
    }

    public static List<Price> merge(List<Price> daily, List<Price> weekly, LocalDate firstOfSource,
            BigDecimal todaysPrice, LocalDate today) {
        if (todaysPrice == null || todaysPrice.signum() <= 0 || !plausible(daily, weekly, todaysPrice)) {
            return List.of();
        }
        LocalDate seam = firstOfSource == null || firstOfSource.isAfter(today) ? today : firstOfSource;
        LocalDate dailyFrom = today.minusDays(DAILY_DAYS);
        LocalDate oldest = today.minusYears(YEARS);
        TreeMap<LocalDate, Price> byDay = new TreeMap<>();
        for (Price p : daily) {
            if (p.price().signum() > 0 && !p.date().isBefore(dailyFrom) && p.date().isBefore(seam)) {
                byDay.put(p.date(), p);
            }
        }
        LocalDate weeklyUntil = byDay.isEmpty() ? seam : byDay.firstKey();
        for (Price p : weekly) {
            if (p.price().signum() > 0 && !p.date().isBefore(oldest) && p.date().isBefore(weeklyUntil)) {
                byDay.putIfAbsent(p.date(), p);
            }
        }
        return List.copyOf(byDay.values());
    }

    /** The last price of the history (daily first) is at most 10 % off today's price. */
    private static boolean plausible(List<Price> daily, List<Price> weekly, BigDecimal todaysPrice) {
        Price last = (daily.isEmpty() ? weekly : daily).stream().filter(p -> p.price().signum() > 0)
                .max(Comparator.comparing(Price::date)).orElse(null);
        if (last == null) {
            return false;
        }
        BigDecimal off = last.price().divide(todaysPrice, MathContext.DECIMAL64).subtract(BigDecimal.ONE).abs();
        return off.compareTo(TOLERANCE) <= 0;
    }
}
