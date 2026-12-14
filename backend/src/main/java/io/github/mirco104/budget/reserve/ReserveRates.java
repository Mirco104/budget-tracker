package io.github.mirco104.budget.reserve;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * R52, R53: the reserve of a rare item that keeps its money on the item's account (IN_APP). On the first of every month
 * in which the item applies the app books a rate of the monthly share into the reserve, unless the stand already
 * reaches the amount of a payment (the last rate only fills up). A payment of the item takes what the reserve has, at
 * most its amount, by a silent transfer out of it. The stand is everything moved in minus out, in the order of the
 * days; on one day the rate comes first, then other transfers, then payments. No Spring dependencies.
 */
public final class ReserveRates {

    /** A month the item applies in, with its monthly share and the amount of one payment (both without sign). */
    public record Month(YearMonth month, BigDecimal monthly, BigDecimal amount) {
    }

    /** Another transfer into (positive) or out of (negative) the reserve. */
    public record Flow(LocalDate date, BigDecimal amount) {
    }

    /** A payment of the item from the reserve, amount without sign. */
    public record Payment(long id, LocalDate date, BigDecimal amount) {
    }

    /**
     * rates: the new rates per month (0 when none is due), silent: what the reserve pays of each payment, stand: the
     * stand after everything.
     */
    public record Result(Map<YearMonth, BigDecimal> rates, Map<Long, BigDecimal> silent, BigDecimal stand) {
    }

    private ReserveRates() {
    }

    /**
     * months: the months of the item up to the current month; booked: the rates already handled per month (a deleted
     * one with 0), which stay as they are.
     */
    public static Result plan(List<Month> months, Map<YearMonth, BigDecimal> booked, List<Flow> flows,
            List<Payment> payments) {
        record Event(LocalDate date, int order, Object what) {
        }
        List<Event> events = new ArrayList<>();
        months.forEach(m -> events.add(new Event(m.month().atDay(1), 0, m)));
        flows.forEach(f -> events.add(new Event(f.date(), 1, f)));
        payments.forEach(p -> events.add(new Event(p.date(), 2, p)));
        events.sort(Comparator.comparing(Event::date).thenComparing(Event::order));

        Map<YearMonth, BigDecimal> rates = new LinkedHashMap<>();
        Map<Long, BigDecimal> silent = new LinkedHashMap<>();
        BigDecimal stand = BigDecimal.ZERO;
        for (Event event : events) {
            if (event.what() instanceof Month m) {
                BigDecimal rate = booked.get(m.month());
                if (rate == null) {
                    rate = m.monthly().min(m.amount().subtract(stand)).max(BigDecimal.ZERO);
                    rates.put(m.month(), money(rate));
                }
                stand = stand.add(rate);
            } else if (event.what() instanceof Flow f) {
                stand = stand.add(f.amount());
            } else if (event.what() instanceof Payment p) {
                BigDecimal paid = p.amount().min(stand).max(BigDecimal.ZERO);
                silent.put(p.id(), money(paid));
                stand = stand.subtract(paid);
            }
        }
        return new Result(rates, silent, money(stand));
    }

    private static BigDecimal money(BigDecimal value) {
        return value.setScale(2, RoundingMode.HALF_UP);
    }
}
