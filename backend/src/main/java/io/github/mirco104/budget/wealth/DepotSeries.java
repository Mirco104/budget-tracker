package io.github.mirco104.budget.wealth;

import io.github.mirco104.budget.bankaccount.AccountBalance;
import io.github.mirco104.budget.user.WealthLevel;
import io.github.mirco104.budget.wealth.WealthHistory.AssetSeries;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.TreeSet;

/**
 * R75, R76: a depot that has total values. Per day either the total counts (the last one plus the bookings on the depot
 * account after it) or the trades with the cash of the account. With TOTAL the younger entry counts, on the same day the
 * total; with HOLDINGS and TRADES the trades count from the first one in the depot on. When the basis changes, the
 * difference of the two values on that day is paid in or out, never performance. tradeDates are those of the whole
 * depot, assets only the selected ones; account tells whether the account (its cash and the totals) is selected.
 * No Spring dependencies.
 */
public record DepotSeries(WealthLevel level, List<LocalDate> tradeDates, List<AssetSeries> assets,
        List<AccountBalance.Statement> totals, List<AccountBalance.Statement> statements, List<Booking> bookings,
        boolean account) implements WealthHistory.Series {

    /** A booking on the depot account; transfer also for the money side of a trade, trade only for that. */
    public record Booking(AccountBalance.Entry entry, boolean transfer, boolean trade) {

        public Booking(LocalDate date, BigDecimal amount, boolean transfer) {
            this(new AccountBalance.Entry(date, amount), transfer, false);
        }

        LocalDate date() {
            return entry.date();
        }

        BigDecimal amount() {
            return entry.amount();
        }
    }

    /** An entered total value; confirms says that it was the unchanged value of the holdings on its day. */
    public record Entry(AccountBalance.Statement value, boolean confirms) {
    }

    /**
     * R75, R76: the total values that can be a basis. A confirmed one stays out while the holdings give the value of its
     * day, so later prices count; where an older total or nothing would count instead, it is a total like any other.
     */
    public static List<AccountBalance.Statement> counting(List<Entry> entries, List<LocalDate> tradeDates) {
        List<AccountBalance.Statement> counting = new ArrayList<>();
        entries.stream().sorted(Comparator.comparing(e -> e.value().date())).forEach(entry -> {
            LocalDate trade = last(tradeDates, entry.value().date());
            boolean holdings = trade != null
                    && (counting.isEmpty() || trade.isAfter(counting.get(counting.size() - 1).date()));
            if (!entry.confirms() || !holdings) {
                counting.add(entry.value());
            }
        });
        return counting;
    }

    /** R76: whether the total value is the basis on the day; else the trades and the cash. */
    public boolean totalCounts(LocalDate day) {
        LocalDate total = last(totals.stream().map(AccountBalance.Statement::date).toList(), day);
        LocalDate trade = last(tradeDates, day);
        return total != null && (trade == null || (level == WealthLevel.TOTAL && !trade.isAfter(total)));
    }

    @Override
    public BigDecimal valueOn(LocalDate day) {
        return value(totalCounts(day), day);
    }

    /** The cash before the first entry, counted back from the first balance (R63). */
    @Override
    public BigDecimal opening() {
        return firstDay() == null ? BigDecimal.ZERO : cash(firstDay().minusDays(1));
    }

    @Override
    public LocalDate firstDay() {
        List<LocalDate> days = new ArrayList<>();
        assets.forEach(a -> a.payments().forEach(f -> days.add(f.date())));
        if (account) {
            totals.forEach(t -> days.add(t.date()));
            statements.forEach(s -> days.add(s.date()));
            bookings.forEach(b -> days.add(b.date()));
        }
        return days.stream().min(LocalDate::compareTo).orElse(null);
    }

    /** What was paid in (+) or taken out (−) per day; the cash counts as paid in as it stands (R63). */
    @Override
    public List<PeriodReturn.Flow> payments() {
        List<PeriodReturn.Flow> trades = assets.stream().flatMap(a -> a.payments().stream()).toList();
        TreeSet<LocalDate> days = new TreeSet<>(tradeDates);
        totals.forEach(t -> days.add(t.date()));
        // R43: a gap to the next balance lies on its day in a depot with holdings, else on the day after the older one
        statements.forEach(s -> days.addAll(List.of(s.date(), s.date().plusDays(1))));
        bookings.forEach(b -> days.add(b.date()));

        List<PeriodReturn.Flow> payments = new ArrayList<>();
        boolean before = false;
        BigDecimal cash = opening();
        for (LocalDate day : days) {
            BigDecimal cashNow = cash(day);
            // The money of the day on the basis before it; a change of the basis then adds the step between the values
            BigDecimal amount = before ? transfers(day)
                    : sum(trades.stream().filter(f -> f.date().equals(day)).map(PeriodReturn.Flow::amount).toList())
                            .add(cashNow.subtract(cash));
            boolean now = totalCounts(day);
            if (now != before) {
                amount = amount.add(value(now, day)).subtract(value(before, day));
            }
            if (amount.signum() != 0) {
                payments.add(new PeriodReturn.Flow(day, amount));
            }
            before = now;
            cash = cashNow;
        }
        return payments;
    }

    private BigDecimal value(boolean total, LocalDate day) {
        if (!total) {
            return sum(assets.stream().map(a -> a.valueOn(day)).toList()).add(cash(day));
        }
        if (!account) {
            return BigDecimal.ZERO;
        }
        AccountBalance.Statement last = totals.stream().filter(t -> !t.date().isAfter(day))
                .max(Comparator.comparing(AccountBalance.Statement::date)).orElse(null);
        // R109: like the balance of an account; what a trade of its day cost moved into the assets the total has in it
        return AccountBalance.balance(last, bookings.stream()
                .filter(b -> last == null || !b.trade() || !b.date().equals(last.date())).map(Booking::entry).toList(), day);
    }

    private BigDecimal transfers(LocalDate day) {
        return account ? sum(bookings.stream().filter(b -> b.transfer() && b.date().equals(day)).map(Booking::amount).toList())
                : BigDecimal.ZERO;
    }

    private BigDecimal cash(LocalDate day) {
        return account ? AccountBalance.inHistory(statements,
                bookings.stream().map(Booking::entry).toList(), day) : BigDecimal.ZERO;
    }

    private static LocalDate last(List<LocalDate> dates, LocalDate day) {
        return dates.stream().filter(d -> !d.isAfter(day)).max(LocalDate::compareTo).orElse(null);
    }

    private static BigDecimal sum(List<BigDecimal> amounts) {
        return amounts.stream().reduce(BigDecimal.ZERO, BigDecimal::add);
    }
}
