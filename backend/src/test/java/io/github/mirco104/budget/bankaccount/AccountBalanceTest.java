package io.github.mirco104.budget.bankaccount;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import io.github.mirco104.budget.bankaccount.AccountBalance.Entry;
import io.github.mirco104.budget.bankaccount.AccountBalance.Statement;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Rule P11: app balance of an account and the difference to a balance from the bank. */
class AccountBalanceTest {

    private static Entry entry(String date, String amount) {
        return new Entry(LocalDate.parse(date), new BigDecimal(amount));
    }

    private static final List<Entry> ENTRIES = List.of(
            entry("2026-10-28", "-50"), entry("2026-11-01", "2500"), entry("2026-11-03", "-900"),
            entry("2026-11-10", "-40.10"));

    @Test
    void withoutAStatementTheBalanceIsTheSumOfAllBookings() {
        assertThat(AccountBalance.balance(null, ENTRIES, LocalDate.parse("2026-11-13"))).isEqualByComparingTo("1509.90");
    }

    @Test
    void theLastStatementPlusTheBookingsAfterItsDay() {
        Statement statement = new Statement(LocalDate.parse("2026-11-01"), new BigDecimal("3000"));

        // The bookings of the statement day are in the statement already
        assertThat(AccountBalance.balance(statement, ENTRIES, LocalDate.parse("2026-11-13"))).isEqualByComparingTo("2059.90");
        assertThat(AccountBalance.balance(statement, ENTRIES, LocalDate.parse("2026-11-05"))).isEqualByComparingTo("2100.00");
    }

    @Test
    void theDifferenceOfANewStatementIsNotBooked() {
        Statement previous = new Statement(LocalDate.parse("2026-11-01"), new BigDecimal("3000"));
        Statement bank = new Statement(LocalDate.parse("2026-11-10"), new BigDecimal("2000"));

        // App on 10 November: 3000 - 900 - 40.10 = 2059.90; the bank says 2000
        assertThat(AccountBalance.difference(previous, ENTRIES, bank)).isEqualByComparingTo("-59.90");
        assertThat(AccountBalance.difference(null, ENTRIES, new Statement(LocalDate.parse("2026-11-01"),
                new BigDecimal("2450")))).isEqualByComparingTo("0.00");
    }

    @Test
    void theHistoryShowsEveryStatementNewestFirstWithTheDifferenceFromTheOneBefore() {
        // Ticket #135: entered out of order on purpose
        List<Statement> statements = List.of(
                new Statement(LocalDate.parse("2026-11-10"), new BigDecimal("2000")),
                new Statement(LocalDate.parse("2026-11-01"), new BigDecimal("2450")));

        List<AccountBalance.Reconciled> history = AccountBalance.history(statements, ENTRIES);

        assertThat(history).extracting(r -> r.statement().date())
                .containsExactly(LocalDate.parse("2026-11-10"), LocalDate.parse("2026-11-01"));
        // 10 November: app from the statement of 1 November is 2450 - 900 - 40.10 = 1509.90
        assertThat(history.get(0).appBalance()).isEqualByComparingTo("1509.90");
        assertThat(history.get(0).difference()).isEqualByComparingTo("490.10");
        // 1 November: no statement before, app is the sum of the bookings up to that day
        assertThat(history.get(1).appBalance()).isEqualByComparingTo("2450.00");
        assertThat(history.get(1).difference()).isEqualByComparingTo("0.00");
    }

    @Test
    void anEmptyHistoryStaysEmpty() {
        assertThat(AccountBalance.history(List.of(), ENTRIES)).isEmpty();
    }

    // --- R36: variable spending from the balance on the last day of a month (stage 2) ---

    @Test
    void variableSpendingIsTheAppBalanceMinusTheBankBalanceOverAllEverydayAccounts() {
        Statement previous = new Statement(LocalDate.of(2026, 9, 30), new BigDecimal("1000.00"));
        List<Entry> entries = List.of(
                new Entry(LocalDate.of(2026, 10, 1), new BigDecimal("2800.00")),
                new Entry(LocalDate.of(2026, 10, 3), new BigDecimal("-900.00")),
                new Entry(LocalDate.of(2026, 11, 2), new BigDecimal("-50.00")));
        Statement bank = new Statement(LocalDate.of(2026, 10, 31), new BigDecimal("2400.00"));
        BigDecimal giro = AccountBalance.difference(previous, entries, bank);
        BigDecimal second = AccountBalance.difference(null, List.of(), new Statement(LocalDate.of(2026, 10, 31),
                new BigDecimal("-100.00")));

        AccountBalance.Variable variable = AccountBalance.variable(List.of(giro, second));

        assertThat(variable.amount()).isEqualByComparingTo("600.00");
        assertThat(variable.moreThanExpected()).isFalse();
    }

    @Test
    void moreOnTheAccountThanExpectedGivesNoVariableSpending() {
        AccountBalance.Variable variable = AccountBalance.variable(List.of(new BigDecimal("25.50")));

        assertThat(variable.amount()).isEqualByComparingTo("25.50");
        assertThat(variable.moreThanExpected()).isTrue();
    }

    @Test
    void withoutABalanceOnTheLastDayThereIsNoVariableSpending() {
        assertThat(AccountBalance.variable(List.of())).isNull();
    }

    // R36 (23.11.2026): a balance on any day of the month counts, each against the balance before it

    @Test
    void aBalanceInTheMiddleOfTheMonthGivesTheVariableSpendingSinceTheBalanceBefore() {
        List<Statement> statements = List.of(new Statement(LocalDate.parse("2026-10-31"), new BigDecimal("1000.00")),
                new Statement(LocalDate.parse("2026-11-15"), new BigDecimal("2400.00")));

        AccountBalance.Period period = AccountBalance.inMonth(java.time.YearMonth.of(2026, 11), statements, ENTRIES);

        // 1000 + 2500 - 900 - 40.10 (entries up to the 15th) = 2559.90 in the app, 2400 at the bank
        assertThat(period.differences()).singleElement().satisfies(d -> assertThat(d).isEqualByComparingTo("-159.90"));
        assertThat(period.from()).isEqualTo(LocalDate.parse("2026-10-31"));
        assertThat(period.to()).isEqualTo(LocalDate.parse("2026-11-15"));
    }

    @Test
    void twoBalancesInAMonthAddUpToTheWholeMonth() {
        Statement start = new Statement(LocalDate.parse("2026-10-31"), new BigDecimal("1000.00"));
        Statement end = new Statement(LocalDate.parse("2026-11-30"), new BigDecimal("2300.00"));
        List<Statement> both = List.of(start, new Statement(LocalDate.parse("2026-11-15"), new BigDecimal("2400.00")), end);

        AccountBalance.Period period = AccountBalance.inMonth(java.time.YearMonth.of(2026, 11), both, ENTRIES);
        BigDecimal whole = AccountBalance.difference(start, ENTRIES, end);

        assertThat(period.differences()).hasSize(2);
        assertThat(period.differences().stream().reduce(BigDecimal.ZERO, BigDecimal::add)).isEqualByComparingTo(whole);
        assertThat(period.from()).isEqualTo(LocalDate.parse("2026-10-31"));
        assertThat(period.to()).isEqualTo(LocalDate.parse("2026-11-30"));
    }

    @Test
    void theFirstBalanceOfAnAccountIsItsStartAndMeasuresNoSpending() {
        List<Statement> statements = List.of(new Statement(LocalDate.parse("2026-11-15"), new BigDecimal("2400.00")));

        AccountBalance.Period period = AccountBalance.inMonth(java.time.YearMonth.of(2026, 11), statements, ENTRIES);

        assertThat(period.differences()).isEmpty();
        assertThat(period.start()).isEqualTo(LocalDate.parse("2026-11-15"));
    }

    @Test
    void withoutABalanceInTheMonthThePeriodIsEmpty() {
        List<Statement> statements = List.of(new Statement(LocalDate.parse("2026-10-31"), new BigDecimal("1000.00")));

        AccountBalance.Period period = AccountBalance.inMonth(java.time.YearMonth.of(2026, 11), statements, ENTRIES);

        assertThat(period.differences()).isEmpty();
        assertThat(period.to()).isNull();
    }

    private static Statement statement(String date, String amount) {
        return new Statement(LocalDate.parse(date), new BigDecimal(amount));
    }

    @Test
    void fromTheNearestBalanceBackwardsAndAfterTheNewestForwards() {
        // E22 (R43): before a balance it counts back from the next one, after the newest it counts on (P11)
        List<Statement> statements = List.of(statement("2026-11-10", "2000"), statement("2026-11-02", "3000"));

        // 31.10.: 3000 on 2.11. minus the booking of 1.11.
        assertThat(AccountBalance.fromNearest(statements, ENTRIES, LocalDate.parse("2026-10-31")))
                .isEqualByComparingTo("500.00");
        assertThat(AccountBalance.fromNearest(statements, ENTRIES, LocalDate.parse("2026-11-02")))
                .isEqualByComparingTo("3000.00");
        // 5.11.: back from 2000 on 10.11. (the booking of 10.11. is in it), not on from 3000
        assertThat(AccountBalance.fromNearest(statements, ENTRIES, LocalDate.parse("2026-11-05")))
                .isEqualByComparingTo("2040.10");
        assertThat(AccountBalance.fromNearest(statements, ENTRIES, LocalDate.parse("2026-11-30")))
                .isEqualByComparingTo("2000.00");
    }

    /** R63 (decision 150): the wealth counts like the Auswertung; without a balance the bookings are summed up (P11). */
    @Test
    void theHistoryOfTheWealthCountsBackFromTheNearestBalance() {
        List<Statement> statements = List.of(statement("2026-11-10", "2000"), statement("2026-11-02", "3000"));
        for (String day : List.of("2026-10-01", "2026-10-31", "2026-11-02", "2026-11-05", "2026-11-30")) {
            assertThat(AccountBalance.inHistory(statements, ENTRIES, LocalDate.parse(day)))
                    .isEqualTo(AccountBalance.fromNearest(statements, ENTRIES, LocalDate.parse(day)));
            assertThat(AccountBalance.inHistory(List.of(), ENTRIES, LocalDate.parse(day)))
                    .isEqualTo(AccountBalance.balance(null, ENTRIES, LocalDate.parse(day)));
        }
    }

    @Test
    void withoutABalanceThereIsNothingToCountFrom() {
        assertThat(AccountBalance.fromNearest(List.of(), ENTRIES, LocalDate.parse("2026-11-30"))).isNull();
    }

    @Test
    void aGapWhereTheBookingsBetweenTwoBalancesDoNotAddUp() {
        List<Statement> statements = List.of(statement("2026-11-10", "2000"), statement("2026-10-27", "100"),
                statement("2026-11-02", "3000"));

        // 27.10. -> 2.11.: 100 - 50 + 2500 = 2550, the bank says 3000; 2.11. -> 10.11.: 3000 - 900 - 40.10 = 2059.90
        assertThat(AccountBalance.gaps(statements, ENTRIES))
                .containsExactly(
                        new AccountBalance.Gap(LocalDate.parse("2026-10-28"), LocalDate.parse("2026-11-02"),
                                new BigDecimal("450.00")),
                        new AccountBalance.Gap(LocalDate.parse("2026-11-03"), LocalDate.parse("2026-11-10"),
                                new BigDecimal("-59.90")));
    }

    private static Statement withHoldings(String date, String amount) {
        return new Statement(LocalDate.parse(date), new BigDecimal(amount), AccountBalance.Holdings.SAME_DAY);
    }

    private static AccountBalance.Entry booked(String date, String amount) {
        return new AccountBalance.Entry(LocalDate.parse(date), new BigDecimal(amount));
    }

    /** R43 (decision 153): before the first holdings the bookings are summed up; the money went into the assets that day. */
    @Test
    void beforeTheFirstHoldingsOfADepotTheBookingsCount() {
        List<AccountBalance.Entry> entries = List.of(booked("2026-10-05", "200"), booked("2026-11-05", "200"),
                booked("2026-12-28", "200"), booked("2026-12-29", "50"));
        List<Statement> statements = List.of(withHoldings("2026-12-28", "30"));

        for (var day : java.util.Map.of("2026-10-04", "0", "2026-10-31", "200", "2026-12-27", "400", "2026-12-28", "30",
                "2026-12-29", "80").entrySet()) {
            assertThat(AccountBalance.fromNearest(statements, entries, LocalDate.parse(day.getKey())))
                    .as(day.getKey()).isEqualByComparingTo(day.getValue());
        }
        // What was bought is neither a gap nor a check
        assertThat(AccountBalance.checks(statements, entries)).isEmpty();
    }

    /** R43 (decision 153): with holdings every month the balance never falls below zero in between. */
    @Test
    void aDepotWithHoldingsIsNeverCountedBackAndItsGapLiesOnTheDayOfTheBalance() {
        List<AccountBalance.Entry> entries = List.of(booked("2026-06-05", "200"), booked("2026-07-05", "200"),
                booked("2026-08-05", "200"));
        List<Statement> statements = List.of(withHoldings("2026-06-10", "0"), withHoldings("2026-07-10", "0"),
                new Statement(LocalDate.parse("2026-08-10"), new BigDecimal("150"), AccountBalance.Holdings.OTHER_DAY));

        for (var day : java.util.Map.of("2026-06-30", "0", "2026-07-05", "200", "2026-07-09", "200", "2026-07-10", "0",
                "2026-07-31", "0", "2026-08-05", "200", "2026-08-10", "150").entrySet()) {
            assertThat(AccountBalance.inHistory(statements, entries, LocalDate.parse(day.getKey())))
                    .as(day.getKey()).isEqualByComparingTo(day.getValue());
        }
        assertThat(AccountBalance.gaps(statements, entries)).extracting(AccountBalance.Gap::day, AccountBalance.Gap::amount)
                .containsExactly(tuple(LocalDate.parse("2026-08-10"), new BigDecimal("-50.00")));
    }

    @Test
    void noGapWhenTheBookingsAddUp() {
        List<Statement> statements = List.of(statement("2026-11-02", "3000"), statement("2026-11-10", "2059.90"));

        assertThat(AccountBalance.gaps(statements, ENTRIES)).isEmpty();
    }

    // --- R109: on the day of the balance the order of entering decides ---

    private static Entry entered(String date, String amount, long order) {
        return new Entry(LocalDate.parse(date), new BigDecimal(amount), order);
    }

    private static Statement balance(String date, String amount, long order) {
        return new Statement(LocalDate.parse(date), new BigDecimal(amount), AccountBalance.Holdings.NONE, order);
    }

    /** Balance of 1000 entered after booking 5; before it -100 by hand, after it -30 by hand and -7 from the bank. */
    private static final List<Entry> SAME_DAY = List.of(entered("2026-11-09", "-500", 2), entered("2026-11-10", "-100", 5),
            entered("2026-11-10", "-30", 6), entered("2026-11-10", "-7", 0), entered("2026-11-11", "-1", 0));

    @Test
    void aBookingOfTheSameDayCountsWhenItWasEnteredAfterTheBalance() {
        Statement statement = balance("2026-11-10", "1000", 5);

        assertThat(AccountBalance.balance(statement, SAME_DAY, LocalDate.parse("2026-11-10"))).isEqualByComparingTo("970");
        assertThat(AccountBalance.balance(statement, SAME_DAY, LocalDate.parse("2026-11-12"))).isEqualByComparingTo("969");
        // A booking entered later for a day before the balance is in it
        assertThat(AccountBalance.balance(statement, List.of(entered("2026-11-09", "-20", 9)),
                LocalDate.parse("2026-11-12"))).isEqualByComparingTo("1000");
    }

    @Test
    void everyWayToTheBalanceOfADayGivesTheSame() {
        List<Statement> statements = List.of(balance("2026-11-10", "1000", 5));

        for (var day : java.util.Map.of("2026-11-08", "1607", "2026-11-09", "1107", "2026-11-10", "970", "2026-11-11", "969")
                .entrySet()) {
            LocalDate date = LocalDate.parse(day.getKey());
            assertThat(AccountBalance.fromNearest(statements, SAME_DAY, date)).as(day.getKey())
                    .isEqualByComparingTo(day.getValue());
            assertThat(AccountBalance.inHistory(statements, SAME_DAY, date)).as(day.getKey())
                    .isEqualByComparingTo(day.getValue());
        }
    }

    @Test
    void theDifferenceLeavesOutWhatWasEnteredAfterTheBalance() {
        Statement previous = balance("2026-11-08", "1607", 1);
        Statement bank = balance("2026-11-10", "1000", 5);

        assertThat(AccountBalance.difference(previous, SAME_DAY, bank)).isEqualByComparingTo("0");
        assertThat(AccountBalance.history(List.of(previous, bank), SAME_DAY).getFirst().difference()).isEqualByComparingTo("0");
        assertThat(AccountBalance.gaps(List.of(previous, bank), SAME_DAY)).isEmpty();
    }
}
