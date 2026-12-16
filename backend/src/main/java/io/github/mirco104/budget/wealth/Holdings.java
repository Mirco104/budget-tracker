package io.github.mirco104.budget.wealth;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;

/**
 * R60: the holding of one asset from its trades up to a day, with the cost at average cost. A buy adds its units and
 * units × price + fee to the cost; an opening holding ("Bestand übernehmen", R57) adds units × price; a sale lowers the
 * cost in proportion to the units sold, and its proceeds (units × price − fee) minus that share are realized.
 */
public record Holdings(BigDecimal units, BigDecimal cost, BigDecimal averagePrice, BigDecimal realized) {

    public enum TradeKind {
        OPENING, BUY, SELL
    }

    public record Trade(LocalDate date, TradeKind kind, BigDecimal units, BigDecimal price, BigDecimal fee) {
    }

    private static final int UNIT_SCALE = 8;
    private static final int WORK_SCALE = 10;

    public static Holdings of(List<Trade> trades, LocalDate day) {
        BigDecimal units = BigDecimal.ZERO;
        BigDecimal cost = BigDecimal.ZERO;
        BigDecimal realized = BigDecimal.ZERO;
        List<Trade> sorted = trades.stream()
                .filter(t -> !t.date().isAfter(day))
                .sorted(Comparator.comparing(Trade::date))
                .toList();
        for (Trade t : sorted) {
            BigDecimal fee = t.fee() == null ? BigDecimal.ZERO : t.fee();
            switch (t.kind()) {
                case OPENING -> {
                    units = units.add(t.units());
                    cost = cost.add(t.units().multiply(t.price()));
                }
                case BUY -> {
                    units = units.add(t.units());
                    cost = cost.add(t.units().multiply(t.price())).add(fee);
                }
                case SELL -> {
                    if (units.signum() == 0) {
                        continue;
                    }
                    BigDecimal sold = t.units().min(units);
                    BigDecimal share = cost.multiply(sold).divide(units, WORK_SCALE, RoundingMode.HALF_UP);
                    realized = realized.add(sold.multiply(t.price()).subtract(fee).subtract(share));
                    cost = cost.subtract(share);
                    units = units.subtract(sold);
                }
            }
        }
        BigDecimal average = units.signum() == 0 ? null : cost.divide(units, 2, RoundingMode.HALF_UP);
        return new Holdings(units.setScale(UNIT_SCALE, RoundingMode.HALF_UP).stripTrailingZeros(),
                units.signum() == 0 ? BigDecimal.ZERO.setScale(2) : cost.setScale(2, RoundingMode.HALF_UP),
                average, realized.setScale(2, RoundingMode.HALF_UP));
    }
}
