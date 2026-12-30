package io.github.mirco104.budget.wealth;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.List;

/** R55: net worth = accounts + depots + real assets − debts; R68: an item is worth its last value on or before a day. */
public record NetWorth(BigDecimal accounts, BigDecimal depots, BigDecimal realAssets, BigDecimal debts, BigDecimal total) {

    public record Value(LocalDate date, BigDecimal amount) {
    }

    public static NetWorth of(BigDecimal accounts, BigDecimal depots, BigDecimal realAssets, BigDecimal debts) {
        BigDecimal total = accounts.add(depots).add(realAssets).subtract(debts).setScale(2, RoundingMode.HALF_UP);
        return new NetWorth(accounts, depots, realAssets, debts, total);
    }

    /** The last value on or before the day, 0 before the first one. */
    public static BigDecimal valueOn(List<Value> values, LocalDate day) {
        Value best = null;
        for (Value v : values) {
            if (!v.date().isAfter(day) && (best == null || v.date().isAfter(best.date()))) {
                best = v;
            }
        }
        return best == null ? BigDecimal.ZERO : best.amount();
    }
}
