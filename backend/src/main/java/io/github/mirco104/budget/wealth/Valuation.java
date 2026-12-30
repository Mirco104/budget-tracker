package io.github.mirco104.budget.wealth;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.List;

/** R60, R61: the price of an asset on a day is its last price on or before it; the value is units × price. */
public final class Valuation {

    public record Price(LocalDate date, BigDecimal price) {
    }

    private Valuation() {
    }

    /** The last price on or before the day, null without one. */
    public static Price priceOn(List<Price> prices, LocalDate day) {
        Price best = null;
        for (Price p : prices) {
            if (!p.date().isAfter(day) && (best == null || p.date().isAfter(best.date()))) {
                best = p;
            }
        }
        return best;
    }

    /** units × the price on the day, scale 2; null without a price. */
    public static BigDecimal value(BigDecimal units, List<Price> prices, LocalDate day) {
        Price price = priceOn(prices, day);
        return price == null ? null : units.multiply(price.price()).setScale(2, RoundingMode.HALF_UP);
    }

    /** R61: the prices of the quote source and by hand together; on the same day the price by hand wins. */
    public static List<Price> merge(List<Price> automatic, List<Price> byHand) {
        java.util.TreeMap<LocalDate, Price> byDay = new java.util.TreeMap<>();
        automatic.forEach(p -> byDay.put(p.date(), p));
        byHand.forEach(p -> byDay.put(p.date(), p));
        return List.copyOf(byDay.values());
    }
}
