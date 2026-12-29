package io.github.mirco104.budget.pot;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.mirco104.budget.pot.PotCalculator.Entry;
import io.github.mirco104.budget.pot.PotCalculator.Kind;
import io.github.mirco104.budget.pot.PotCalculator.Result;
import java.math.BigDecimal;
import java.math.MathContext;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.Test;

/** R88, R89 (section 30): the stand of a saving goal and of a reserve, its history and what it pays of an expense. */
class PotCalculatorTest {

    private static final LocalDate DEC_10 = LocalDate.of(2026, 12, 10);

    @Test
    void addsUpWhatCameInAndTakesPaymentsOut() {
        Result result = PotCalculator.of(List.of(
                in("2026-10-01", Kind.OPENING, "100", 0),
                in("2026-10-05", Kind.RATE, "50", 1),
                in("2026-11-05", Kind.TRANSFER, "30", 2),
                in("2026-11-10", Kind.TRANSFER, "-20", 3),
                in("2026-11-30", Kind.LEFTOVER, "15.50", 0),
                payment("2026-12-01", "60", 4)));

        assertThat(result.standAt(LocalDate.of(2026, 9, 30))).isEqualByComparingTo("0");
        assertThat(result.standAt(LocalDate.of(2026, 10, 5))).isEqualByComparingTo("150.00");
        assertThat(result.standAt(LocalDate.of(2026, 11, 30))).isEqualByComparingTo("175.50");
        assertThat(result.standAt(DEC_10)).isEqualByComparingTo("115.50");
        assertThat(result.covered(4)).isEqualByComparingTo("60.00");
        assertThat(result.lines()).extracting(l -> l.amount().toPlainString())
                .containsExactly("100.00", "50.00", "30.00", "-20.00", "15.50", "-60.00");
    }

    // R88: an expense takes at most what is there; the rest counts in the budget
    @Test
    void aPaymentTakesAtMostTheStand() {
        Result result = PotCalculator.of(List.of(
                in("2026-10-01", Kind.OPENING, "100", 0),
                payment("2026-10-02", "80", 1), payment("2026-10-03", "80", 2), payment("2026-10-04", "80", 3)));

        assertThat(result.covered(1)).isEqualByComparingTo("80.00");
        assertThat(result.covered(2)).isEqualByComparingTo("20.00");
        assertThat(result.covered(3)).isEqualByComparingTo("0.00");
        assertThat(result.standAt(DEC_10)).isEqualByComparingTo("0");
    }

    // R88: on one day first what comes in, then by hand, then the expenses by id, whatever the order of the list
    @Test
    void theOrderOfADay() {
        List<Entry> entries = new ArrayList<>(List.of(
                payment("2026-12-01", "70", 9), payment("2026-12-01", "70", 8),
                in("2026-12-01", Kind.MANUAL, "-10", 1), in("2026-12-01", Kind.RATE, "110", 20)));
        Result result = PotCalculator.of(entries);
        assertThat(result.covered(8)).isEqualByComparingTo("70.00");
        assertThat(result.covered(9)).isEqualByComparingTo("30.00");
        Collections.reverse(entries);
        assertThat(PotCalculator.of(entries).lines()).isEqualTo(result.lines());
    }

    // R88: never below 0; the history shows what really went out
    @Test
    void neverGoesBelowZero() {
        Result result = PotCalculator.of(List.of(
                in("2026-10-01", Kind.OPENING, "30", 0),
                in("2026-10-02", Kind.TRANSFER, "-50", 1),
                in("2026-10-03", Kind.RATE, "10", 2)));
        assertThat(result.standAt(DEC_10)).isEqualByComparingTo("10.00");
        assertThat(result.lines().get(1).amount()).isEqualByComparingTo("-30.00");
    }

    // R89: the monthly share on the 1st, at most up to one payment; rounded only at the end
    @Test
    void aReserveGrowsToOnePayment() {
        List<Entry> entries = shares("100", 3, YearMonth.of(2026, 1), 5);
        Result result = PotCalculator.of(entries);
        assertThat(result.standAt(LocalDate.of(2026, 1, 1))).isEqualByComparingTo("33.33");
        assertThat(result.standAt(LocalDate.of(2026, 2, 28))).isEqualByComparingTo("66.67");
        assertThat(result.standAt(LocalDate.of(2026, 3, 1))).isEqualByComparingTo("100.00");
        assertThat(result.standAt(DEC_10)).isEqualByComparingTo("100.00");
        assertThat(result.setAsideIn(YearMonth.of(2026, 2))).isEqualByComparingTo("33.33");
        assertThat(result.setAsideIn(YearMonth.of(2026, 4))).isEqualByComparingTo("0.00");
    }

    // R89: three thirds pay the whole amount, no cent stays for the budget
    @Test
    void theRoundingLeavesNoCentOver() {
        List<Entry> entries = shares("100", 3, YearMonth.of(2026, 1), 4);
        entries.add(payment("2026-03-15", "100", 5));
        Result result = PotCalculator.of(entries);
        assertThat(result.covered(5)).isEqualByComparingTo("100.00");
        assertThat(result.standAt(LocalDate.of(2026, 3, 31))).isEqualByComparingTo("0.00");
        assertThat(result.standAt(LocalDate.of(2026, 4, 1))).isEqualByComparingTo("33.33");
    }

    // R88 "Stand ändern", R97: the difference brings the stand of the day to the wanted one, also after payments
    @Test
    void theDifferenceToAWantedStand() {
        List<Entry> entries = new ArrayList<>(List.of(in("2026-12-01", Kind.RATE, "100", 1)));
        assertDifference(entries, "250", "150.00");
        assertDifference(entries, "0", "-100.00");
        assertDifference(entries, "100", "0.00");
        // A payment of the same day took everything; the manual entry comes before it
        entries.add(payment("2026-12-10", "130", 2));
        assertDifference(entries, "0", "0.00");
        assertDifference(entries, "50", "80.00");
    }

    // Decision 165: a taken over goal starts with the difference, so its past payments stay covered
    @Test
    void theStartThatLeadsToAWantedStand() {
        List<Entry> entries = List.of(in("2026-10-05", Kind.RATE, "50", 1), payment("2026-10-10", "120", 2));
        assertThat(PotCalculator.start(entries, DEC_10, new BigDecimal("400"))).isEqualByComparingTo("470.00");
        // Less than the entries bring: only a change on the day itself helps
        assertThat(PotCalculator.start(List.of(in("2026-10-05", Kind.RATE, "50", 1)), DEC_10, new BigDecimal("20"))).isNull();
    }

    private static void assertDifference(List<Entry> entries, String wanted, String expected) {
        BigDecimal difference = PotCalculator.difference(entries, DEC_10, new BigDecimal(wanted));
        assertThat(difference).isEqualByComparingTo(expected);
        List<Entry> after = new ArrayList<>(entries);
        after.add(new Entry(DEC_10, Kind.MANUAL, difference, null, null, 99));
        assertThat(PotCalculator.of(after).standAt(DEC_10)).isEqualByComparingTo(wanted);
    }

    private static List<Entry> shares(String amount, int months, YearMonth from, int count) {
        BigDecimal payment = new BigDecimal(amount);
        BigDecimal monthly = payment.divide(BigDecimal.valueOf(months), MathContext.DECIMAL64);
        List<Entry> entries = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            entries.add(Entry.share(from.plusMonths(i), monthly, payment));
        }
        return entries;
    }

    private static Entry in(String date, Kind kind, String amount, long id) {
        return new Entry(LocalDate.parse(date), kind, new BigDecimal(amount), null, null, id);
    }

    private static Entry payment(String date, String amount, long id) {
        return new Entry(LocalDate.parse(date), Kind.PAYMENT, new BigDecimal(amount), null, id, id);
    }
}
