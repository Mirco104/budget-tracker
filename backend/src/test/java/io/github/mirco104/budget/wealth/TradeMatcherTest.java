package io.github.mirco104.budget.wealth;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.mirco104.budget.wealth.TradeMatcher.Booking;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** R70: saved bookings that may be the money side of a trade, the best first. */
class TradeMatcherTest {

    private static final LocalDate DAY = LocalDate.parse("2026-12-10");

    private static Booking booking(long id, long account, String date, String amount, boolean assigned) {
        return new Booking(id, account, LocalDate.parse(date), new BigDecimal(amount), assigned);
    }

    @Test
    void amountWithinOneEuroAndDateWithinFiveDays() {
        List<Booking> bookings = List.of(
                booking(1, 9, "2026-12-10", "-401.00", false),
                booking(2, 9, "2026-12-10", "-401.01", false),
                booking(3, 9, "2026-12-15", "-400.00", false),
                booking(4, 9, "2026-12-16", "-400.00", false),
                booking(5, 9, "2026-12-05", "-399.00", false));

        assertThat(TradeMatcher.matches(bookings, Set.of(9L), new BigDecimal("-400.00"), DAY))
                .extracting(Booking::id).containsExactly(3L, 1L, 5L);
    }

    @Test
    void onlyOnTheGivenAccountsAndNotYetAssigned() {
        List<Booking> bookings = List.of(
                booking(1, 8, "2026-12-10", "-400.00", false),
                booking(2, 9, "2026-12-10", "-400.00", true),
                booking(3, 7, "2026-12-11", "-400.00", false));

        assertThat(TradeMatcher.matches(bookings, Set.of(7L, 9L), new BigDecimal("-400.00"), DAY))
                .extracting(Booking::id).containsExactly(3L);
    }

    @Test
    void theSmallestDifferenceInAmountFirstThenInDate() {
        List<Booking> bookings = List.of(
                booking(1, 9, "2026-12-10", "-400.50", false),
                booking(2, 9, "2026-12-13", "-400.00", false),
                booking(3, 9, "2026-12-11", "-400.00", false));

        assertThat(TradeMatcher.matches(bookings, Set.of(9L), new BigDecimal("-400.00"), DAY))
                .extracting(Booking::id).containsExactly(3L, 2L, 1L);
    }

    @Test
    void aSaleLooksForAnInflow() {
        List<Booking> bookings = List.of(
                booking(1, 9, "2026-12-10", "-400.00", false),
                booking(2, 9, "2026-12-10", "400.00", false));

        assertThat(TradeMatcher.matches(bookings, Set.of(9L), new BigDecimal("400.00"), DAY))
                .extracting(Booking::id).containsExactly(2L);
    }
}
