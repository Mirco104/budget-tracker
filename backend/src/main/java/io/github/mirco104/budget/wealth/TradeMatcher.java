package io.github.mirco104.budget.wealth;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

/**
 * R70: the saved bookings that may be the money side of a trade: not yet assigned to an asset, on one of the given
 * accounts, amount within ±1.00 € of the expected signed amount, date at most 5 days apart; the smallest difference in
 * amount first, then in date. Only a suggestion; the user confirms.
 */
public final class TradeMatcher {

    public static final BigDecimal MAX_AMOUNT_DIFFERENCE = BigDecimal.ONE;
    public static final int MAX_DAYS = 5;

    public record Booking(long id, long accountId, LocalDate date, BigDecimal amount, boolean assigned) {
    }

    private TradeMatcher() {
    }

    public static List<Booking> matches(List<Booking> bookings, Set<Long> accountIds, BigDecimal expected,
            LocalDate date) {
        return bookings.stream()
                .filter(b -> !b.assigned())
                .filter(b -> accountIds.contains(b.accountId()))
                .filter(b -> b.amount().signum() == expected.signum())
                .filter(b -> amountDifference(b, expected).compareTo(MAX_AMOUNT_DIFFERENCE) <= 0)
                .filter(b -> dayDifference(b, date) <= MAX_DAYS)
                .sorted(Comparator.comparing((Booking b) -> amountDifference(b, expected))
                        .thenComparingLong(b -> dayDifference(b, date))
                        .thenComparingLong(Booking::id))
                .toList();
    }

    private static BigDecimal amountDifference(Booking booking, BigDecimal expected) {
        return booking.amount().subtract(expected).abs();
    }

    private static long dayDifference(Booking booking, LocalDate date) {
        return Math.abs(ChronoUnit.DAYS.between(booking.date(), date));
    }
}
