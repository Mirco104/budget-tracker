package io.github.mirco104.budget.wealth;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * R63: the history of the selection, counted back from trades, prices and dated values (no snapshots). An asset is
 * worth units × price (its cost without a price) and paid in the money of its trades (Holdings.payments); a depot with
 * total values counts by its basis (DepotSeries); a real asset steps with its values and its first value in the period counts as paid in; accounts are cash
 * (value = paid in). With subtractDebts the remaining debt is taken off value and paid in. otherFlows gives what
 * accounts, real assets and debts paid in between the points, for the return over the selection (R62).
 */
public final class WealthHistory {

    /** Something whose value and payments are known for every day. */
    public interface Series {

        BigDecimal valueOn(LocalDate day);

        /** What was paid in (+) or taken out (−), each at its day. */
        List<PeriodReturn.Flow> payments();

        /** What was there before the first payment; it counts as paid in from the start. */
        default BigDecimal opening() {
            return BigDecimal.ZERO;
        }

        /** The day of the first entry, null without one. */
        default LocalDate firstDay() {
            return payments().stream().map(PeriodReturn.Flow::date).min(LocalDate::compareTo).orElse(null);
        }
    }

    /** An asset in one depot (a holding sets only the one of its depot, R72). */
    public record AssetSeries(List<Holdings.Trade> trades, List<Valuation.Price> prices) implements Series {

        @Override
        public BigDecimal valueOn(LocalDate day) {
            Holdings holdings = Holdings.of(trades, day);
            BigDecimal worth = Valuation.value(holdings.units(), prices, day);
            return worth == null ? holdings.cost() : worth;
        }

        @Override
        public List<PeriodReturn.Flow> payments() {
            return Holdings.payments(trades, prices);
        }
    }

    public record Point(LocalDate date, BigDecimal value, BigDecimal paidIn) {
    }

    private WealthHistory() {
    }

    /** The start of the period, every month end after it and the last day. */
    public static List<LocalDate> days(LocalDate from, LocalDate to) {
        List<LocalDate> days = new ArrayList<>();
        days.add(from);
        YearMonth month = YearMonth.from(from);
        while (true) {
            LocalDate end = month.atEndOfMonth();
            if (!end.isBefore(to)) {
                break;
            }
            if (end.isAfter(from)) {
                days.add(end);
            }
            month = month.plusMonths(1);
        }
        if (to.isAfter(from)) {
            days.add(to);
        }
        return days;
    }

    public static List<Point> points(List<LocalDate> days, List<? extends Series> assets, List<List<NetWorth.Value>> realAssets,
            List<List<NetWorth.Value>> debts, Map<LocalDate, BigDecimal> cash, boolean subtractDebts) {
        List<Point> points = new ArrayList<>();
        if (days.isEmpty()) {
            return points;
        }
        LocalDate first = days.get(0);
        List<PeriodReturn.Flow> payments = payments(assets);
        BigDecimal opening = assets.stream().map(Series::opening).reduce(BigDecimal.ZERO, BigDecimal::add);
        for (LocalDate day : days) {
            BigDecimal value = BigDecimal.ZERO;
            BigDecimal paidIn = opening.add(paidIn(payments, day));
            for (Series series : assets) {
                value = value.add(series.valueOn(day));
            }
            for (List<NetWorth.Value> item : realAssets) {
                value = value.add(NetWorth.valueOn(item, day));
                paidIn = paidIn.add(firstValue(item, first, day));
            }
            BigDecimal money = cash.getOrDefault(day, BigDecimal.ZERO);
            value = value.add(money);
            paidIn = paidIn.add(money);
            if (subtractDebts) {
                for (List<NetWorth.Value> debt : debts) {
                    BigDecimal rest = NetWorth.valueOn(debt, day);
                    value = value.subtract(rest);
                    paidIn = paidIn.subtract(rest);
                }
            }
            points.add(new Point(day, value.setScale(2, RoundingMode.HALF_UP), paidIn.setScale(2, RoundingMode.HALF_UP)));
        }
        return points;
    }

    /**
     * R62 over the whole selection: the flows beside the trades of the assets, as the step of what accounts, real
     * assets and (taken off) debts paid in from one point to the next, dated at the later point. Zero steps are left out.
     */
    public static List<PeriodReturn.Flow> otherFlows(List<Point> points, List<? extends Series> assets) {
        List<PeriodReturn.Flow> payments = payments(assets);
        List<PeriodReturn.Flow> flows = new ArrayList<>();
        BigDecimal before = null;
        for (Point point : points) {
            // In cents like the point, so rounding is no flow
            BigDecimal other = point.paidIn().subtract(paidIn(payments, point.date()).setScale(2, RoundingMode.HALF_UP));
            if (before != null && other.compareTo(before) != 0) {
                flows.add(new PeriodReturn.Flow(point.date(), other.subtract(before).setScale(2, RoundingMode.HALF_UP)));
            }
            before = other;
        }
        return flows;
    }

    private static List<PeriodReturn.Flow> payments(List<? extends Series> assets) {
        return assets.stream().flatMap(series -> series.payments().stream()).toList();
    }

    private static BigDecimal paidIn(List<PeriodReturn.Flow> payments, LocalDate day) {
        return payments.stream().filter(f -> !f.date().isAfter(day)).map(PeriodReturn.Flow::amount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    /** R63: the first value of a real asset in the period (on the first day, or its first value after it). */
    private static BigDecimal firstValue(List<NetWorth.Value> values, LocalDate first, LocalDate day) {
        BigDecimal atStart = NetWorth.valueOn(values, first);
        if (atStart.signum() != 0 || values.stream().anyMatch(v -> !v.date().isAfter(first))) {
            return atStart;
        }
        return values.stream().filter(v -> !v.date().isAfter(day))
                .min(java.util.Comparator.comparing(NetWorth.Value::date))
                .map(NetWorth.Value::amount).orElse(BigDecimal.ZERO);
    }
}
