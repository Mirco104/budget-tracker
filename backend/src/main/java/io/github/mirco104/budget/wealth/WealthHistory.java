package io.github.mirco104.budget.wealth;

import io.github.mirco104.budget.wealth.Holdings.TradeKind;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * R63: the history of the selection, counted back from trades, prices and dated values (no snapshots). An asset is
 * worth units × price (its cost without a price) and paid in the money of its trades (buys + fees − proceeds of
 * sales); a real asset steps with its values and its first value in the period counts as paid in; accounts are cash
 * (value = paid in). With subtractDebts the remaining debt is taken off value and paid in. otherFlows gives what
 * accounts, real assets and debts paid in between the points, for the return over the selection (R62).
 */
public final class WealthHistory {

    public record AssetSeries(List<Holdings.Trade> trades, List<Valuation.Price> prices) {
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

    public static List<Point> points(List<LocalDate> days, List<AssetSeries> assets, List<List<NetWorth.Value>> realAssets,
            List<List<NetWorth.Value>> debts, Map<LocalDate, BigDecimal> cash, boolean subtractDebts) {
        List<Point> points = new ArrayList<>();
        if (days.isEmpty()) {
            return points;
        }
        LocalDate first = days.get(0);
        for (LocalDate day : days) {
            BigDecimal value = BigDecimal.ZERO;
            BigDecimal paidIn = BigDecimal.ZERO;
            for (AssetSeries series : assets) {
                Holdings holdings = Holdings.of(series.trades(), day);
                BigDecimal worth = Valuation.value(holdings.units(), series.prices(), day);
                value = value.add(worth == null ? holdings.cost() : worth);
                paidIn = paidIn.add(paidIn(series.trades(), day));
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
    public static List<PeriodReturn.Flow> otherFlows(List<Point> points, List<AssetSeries> assets) {
        List<PeriodReturn.Flow> flows = new ArrayList<>();
        BigDecimal before = null;
        for (Point point : points) {
            BigDecimal assetsPaid = BigDecimal.ZERO;
            for (AssetSeries series : assets) {
                assetsPaid = assetsPaid.add(paidIn(series.trades(), point.date()));
            }
            BigDecimal other = point.paidIn().subtract(assetsPaid);
            if (before != null && other.compareTo(before) != 0) {
                flows.add(new PeriodReturn.Flow(point.date(), other.subtract(before).setScale(2, RoundingMode.HALF_UP)));
            }
            before = other;
        }
        return flows;
    }

    private static BigDecimal paidIn(List<Holdings.Trade> trades, LocalDate day) {
        BigDecimal sum = BigDecimal.ZERO;
        for (Holdings.Trade t : trades) {
            if (t.date().isAfter(day)) {
                continue;
            }
            BigDecimal amount = t.units().multiply(t.price());
            BigDecimal fee = t.fee() == null ? BigDecimal.ZERO : t.fee();
            sum = t.kind() == TradeKind.SELL ? sum.subtract(amount.subtract(fee)) : sum.add(amount).add(fee);
        }
        return sum;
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
