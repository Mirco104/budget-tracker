package io.github.mirco104.budget.wealth;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * R60: the holding of one asset in one depot from its trades up to a day, with the cost at average cost. A buy adds its
 * units and units × price + fee to the cost; a holding (R72, "Bestand") sets units and cost and so replaces everything
 * before it; a sale lowers the cost in proportion to the units sold, and its proceeds (units × price − fee) minus that
 * share are realized. On the same day the order of entry counts, which is the order of the given list.
 */
public record Holdings(BigDecimal units, BigDecimal cost, BigDecimal averagePrice, BigDecimal realized) {

    public enum TradeKind {
        HOLDING, BUY, SELL
    }

    public record Trade(LocalDate date, TradeKind kind, BigDecimal units, BigDecimal price, BigDecimal fee) {
    }

    private static final int UNIT_SCALE = 8;
    private static final int WORK_SCALE = 10;
    private static final int PRICE_SCALE = SecurityTrade.PRICE_SCALE;

    /** Units, cost and realized result while the trades are applied one after the other. */
    private static final class Running {
        private BigDecimal units = BigDecimal.ZERO;
        private BigDecimal cost = BigDecimal.ZERO;
        private BigDecimal realized = BigDecimal.ZERO;

        private void apply(Trade t) {
            BigDecimal fee = fee(t);
            switch (t.kind()) {
                case HOLDING -> {
                    units = t.units();
                    cost = t.units().multiply(t.price());
                }
                case BUY -> {
                    units = units.add(t.units());
                    cost = cost.add(t.units().multiply(t.price())).add(fee);
                }
                case SELL -> {
                    if (units.signum() == 0) {
                        return;
                    }
                    BigDecimal sold = t.units().min(units);
                    BigDecimal share = cost.multiply(sold).divide(units, WORK_SCALE, RoundingMode.HALF_UP);
                    realized = realized.add(sold.multiply(t.price()).subtract(fee).subtract(share));
                    cost = cost.subtract(share);
                    units = units.subtract(sold);
                }
            }
        }
    }

    public static Holdings of(List<Trade> trades, LocalDate day) {
        Running running = new Running();
        byDate(trades).stream().filter(t -> !t.date().isAfter(day)).forEach(running::apply);
        return of(running.units, running.cost, running.realized);
    }

    /** One asset over several depots (decision 127): each depot has its own holding, since a holding sets only its own. */
    public static Holdings sum(List<Holdings> depots) {
        return of(depots.stream().map(Holdings::units).reduce(BigDecimal.ZERO, BigDecimal::add),
                depots.stream().map(Holdings::cost).reduce(BigDecimal.ZERO, BigDecimal::add),
                depots.stream().map(Holdings::realized).reduce(BigDecimal.ZERO, BigDecimal::add));
    }

    private static Holdings of(BigDecimal units, BigDecimal cost, BigDecimal realized) {
        BigDecimal average = units.signum() == 0 ? null : cost.divide(units, 2, RoundingMode.HALF_UP);
        return new Holdings(units.setScale(UNIT_SCALE, RoundingMode.HALF_UP).stripTrailingZeros(),
                units.signum() == 0 ? BigDecimal.ZERO.setScale(2) : cost.setScale(2, RoundingMode.HALF_UP),
                average, realized.setScale(2, RoundingMode.HALF_UP));
    }

    /** cost ÷ units as exact as a price is stored, so taking it over into a new holding keeps the cost; null without units. */
    public static BigDecimal exactAverage(BigDecimal cost, BigDecimal units) {
        return units.signum() == 0 ? null : cost.divide(units, PRICE_SCALE, RoundingMode.HALF_UP);
    }

    /** R77: the average price as exactAverage of the last units up to the day, also as kept by a holding of 0 units; null without any. */
    public static BigDecimal lastAverage(List<Trade> trades, LocalDate day) {
        Running running = new Running();
        BigDecimal average = null;
        for (Trade t : byDate(trades)) {
            if (!t.date().isAfter(day)) {
                running.apply(t);
                if (running.units.signum() != 0) {
                    average = exactAverage(running.cost, running.units);
                } else if (t.kind() == TradeKind.HOLDING && t.price().signum() > 0) {
                    average = t.price();
                }
            }
        }
        return average;
    }

    /**
     * The money each trade paid in (+) or took out (−), at its day (R62, R63): a buy units × price + fee, a sale its
     * proceeds. R73: a holding with as many or more units the change of the cost; one with fewer units the missing units
     * × the price of the day (without a price the average price before).
     */
    public static List<PeriodReturn.Flow> payments(List<Trade> trades, List<Valuation.Price> prices) {
        List<PeriodReturn.Flow> payments = new ArrayList<>();
        Running running = new Running();
        for (Trade t : byDate(trades)) {
            BigDecimal units = running.units;
            BigDecimal cost = running.cost;
            running.apply(t);
            BigDecimal amount = t.units().multiply(t.price());
            payments.add(new PeriodReturn.Flow(t.date(), switch (t.kind()) {
                case BUY -> amount.add(fee(t));
                case SELL -> amount.subtract(fee(t)).negate();
                case HOLDING -> {
                    if (t.units().compareTo(units) >= 0) {
                        yield running.cost.subtract(cost);
                    }
                    Valuation.Price price = Valuation.priceOn(prices, t.date());
                    yield units.subtract(t.units())
                            .multiply(price != null ? price.price() : cost.divide(units, WORK_SCALE, RoundingMode.HALF_UP))
                            .negate();
                }
            }));
        }
        return payments;
    }

    /** R57: whether the sales exceed the holding at the end of any day. */
    public static boolean negative(List<Trade> trades) {
        List<Trade> sorted = byDate(trades);
        BigDecimal units = BigDecimal.ZERO;
        for (int i = 0; i < sorted.size(); i++) {
            Trade t = sorted.get(i);
            units = switch (t.kind()) {
                case HOLDING -> t.units();
                case BUY -> units.add(t.units());
                case SELL -> units.subtract(t.units());
            };
            boolean endOfDay = i == sorted.size() - 1 || !sorted.get(i + 1).date().equals(t.date());
            if (endOfDay && units.signum() < 0) {
                return true;
            }
        }
        return false;
    }

    // Stable, so trades of one day keep the order of entry (R72)
    private static List<Trade> byDate(List<Trade> trades) {
        return trades.stream().sorted(Comparator.comparing(Trade::date)).toList();
    }

    private static BigDecimal fee(Trade t) {
        return t.fee() == null ? BigDecimal.ZERO : t.fee();
    }
}
