package io.github.mirco104.budget.evaluation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import io.github.mirco104.budget.evaluation.SpendingCalculator.Expense;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Rule R45 from docs/spezifikation.md, section 26: the variable expenses of the Auswertung › Ausgaben. */
class SpendingCalculatorTest {

    private static final YearMonth OCTOBER = YearMonth.of(2026, 10);
    private static final YearMonth NOVEMBER = YearMonth.of(2026, 11);
    private static final YearMonth DECEMBER = YearMonth.of(2026, 12);

    private static Expense expense(long id, String date, String amount, String counterparty, String category) {
        return new Expense(id, LocalDate.parse(date), new BigDecimal(amount), counterparty, category);
    }

    // October 2026: Thursday the 1st; November: Sunday the 1st
    private static final List<Expense> EXPENSES = List.of(
            expense(1, "2026-10-01", "40.00", "Supermarkt Nord", "Lebensmittel"),
            expense(2, "2026-10-03", "8.00", "Bäckerei", "Lebensmittel"),
            expense(3, "2026-10-20", "52.00", "Supermarkt Nord", "Lebensmittel"),
            expense(4, "2026-11-01", "100.00", "Kino", "Freizeit"),
            expense(5, "2026-11-30", "20.00", "Supermarkt Nord", null));

    private SpendingCalculator.Result calculate(YearMonth compare, List<Expense> compareExpenses, LocalDate today) {
        return SpendingCalculator.of(EXPENSES, EXPENSES, List.of(OCTOBER, NOVEMBER), compare, compareExpenses, today,
                new BigDecimal("300.00"));
    }

    @Test
    void keyFiguresOfTheVariableExpenses() {
        SpendingCalculator.Result result = calculate(DECEMBER, List.of(), LocalDate.of(2026, 12, 6));

        assertThat(result.count()).isEqualTo(5);
        // 5 bookings in 2 months = 2.5, rounded HALF_UP
        assertThat(result.perMonth()).isEqualTo(3);
        assertThat(result.total()).isEqualByComparingTo("220.00");
        assertThat(result.average()).isEqualByComparingTo("44.00");
        // Sorted 8, 20, 40, 52, 100: the middle one
        assertThat(result.median()).isEqualByComparingTo("40.00");
    }

    @Test
    void medianOfAnEvenNumberIsTheMeanOfTheTwoMiddleOnes() {
        SpendingCalculator.Result result = SpendingCalculator.of(EXPENSES.subList(0, 4), EXPENSES.subList(0, 4), List.of(OCTOBER, NOVEMBER),
                DECEMBER, List.of(), LocalDate.of(2026, 12, 6), BigDecimal.ZERO);

        // 8, 40, 52, 100
        assertThat(result.median()).isEqualByComparingTo("46.00");
    }

    @Test
    void sumsPerWeekdayStartOnMonday() {
        SpendingCalculator.Result result = calculate(DECEMBER, List.of(), LocalDate.of(2026, 12, 6));

        // 1.10. Thursday 40, 3.10. Saturday 8, 20.10. Tuesday 52, 1.11. Sunday 100, 30.11. Monday 20
        assertThat(result.weekdays()).extracting(SpendingCalculator.Weekday::day, SpendingCalculator.Weekday::total)
                .containsExactly(
                        tuple(1, new BigDecimal("20.00")), tuple(2, new BigDecimal("52.00")),
                        tuple(3, new BigDecimal("0.00")), tuple(4, new BigDecimal("40.00")),
                        tuple(5, new BigDecimal("0.00")), tuple(6, new BigDecimal("8.00")),
                        tuple(7, new BigDecimal("100.00")));
        assertThat(result.topWeekday()).isEqualTo(7);
        // 100 of 220
        assertThat(result.weekdays().get(6).share()).isEqualByComparingTo("45.5");
    }

    @Test
    void shareUntilTheFifteenth() {
        SpendingCalculator.Result result = calculate(DECEMBER, List.of(), LocalDate.of(2026, 12, 6));

        // Until the 15th: 40 + 8 + 100 = 148 of 220
        assertThat(result.shareUntil15()).isEqualByComparingTo("67.3");
    }

    @Test
    void counterpartiesByTheirSumWithTheCategoryOfTheMostMoney() {
        SpendingCalculator.Result result = calculate(DECEMBER, List.of(), LocalDate.of(2026, 12, 6));

        assertThat(result.counterparties())
                .extracting(SpendingCalculator.Counterparty::name, SpendingCalculator.Counterparty::count,
                        SpendingCalculator.Counterparty::total, SpendingCalculator.Counterparty::averagePerMonth,
                        SpendingCalculator.Counterparty::categoryName)
                .containsExactly(
                        tuple("Supermarkt Nord", 3, new BigDecimal("112.00"), new BigDecimal("56.00"), "Lebensmittel"),
                        tuple("Kino", 1, new BigDecimal("100.00"), new BigDecimal("50.00"), "Freizeit"),
                        tuple("Bäckerei", 1, new BigDecimal("8.00"), new BigDecimal("4.00"), "Lebensmittel"));
    }

    @Test
    void largestExpensesFirstTheNewerOneOnATie() {
        List<Expense> expenses = List.of(
                expense(1, "2026-10-01", "50.00", "A", null),
                expense(2, "2026-10-09", "50.00", "B", null),
                expense(3, "2026-10-05", "70.00", "C", null));

        SpendingCalculator.Result result = SpendingCalculator.of(expenses, expenses, List.of(OCTOBER), DECEMBER, List.of(),
                LocalDate.of(2026, 12, 6), BigDecimal.ZERO);

        assertThat(result.largest()).extracting(Expense::id).containsExactly(3L, 2L, 1L);
    }

    @Test
    void smallAmountsBelowTenEuros() {
        SpendingCalculator.Result result = calculate(DECEMBER, List.of(), LocalDate.of(2026, 12, 6));

        assertThat(result.smallCount()).isEqualTo(1);
        assertThat(result.smallTotal()).isEqualByComparingTo("8.00");
    }

    @Test
    void courseOfTheMonthWithTheRunningMonthUntilToday() {
        List<Expense> december = List.of(
                expense(9, "2026-12-02", "30.00", "Supermarkt Nord", null),
                expense(10, "2026-12-05", "15.00", "Bäckerei", null));

        SpendingCalculator.Result result = calculate(DECEMBER, december, LocalDate.of(2026, 12, 6));

        SpendingCalculator.Course course = result.course();
        assertThat(course.month()).isEqualTo("2026-12");
        assertThat(course.running()).isTrue();
        assertThat(course.budgets()).isEqualByComparingTo("300.00");
        assertThat(course.days()).hasSize(31);
        // Day 1: (40 + 100) / 2; day 3: (48 + 100) / 2; day 31: 220 / 2
        assertThat(course.days().get(0).average()).isEqualByComparingTo("70.00");
        assertThat(course.days().get(2).average()).isEqualByComparingTo("74.00");
        assertThat(course.days().get(30).average()).isEqualByComparingTo("110.00");
        assertThat(course.days().get(0).compare()).isEqualByComparingTo("0.00");
        assertThat(course.days().get(5).compare()).isEqualByComparingTo("45.00");
        // After today the running month has no value
        assertThat(course.days().get(6).compare()).isNull();
    }

    @Test
    void aPastCompareMonthRunsToItsLastDayAndStaysThere() {
        SpendingCalculator.Result result = calculate(NOVEMBER,
                EXPENSES.stream().filter(e -> YearMonth.from(e.date()).equals(NOVEMBER)).toList(),
                LocalDate.of(2026, 12, 6));

        assertThat(result.course().running()).isFalse();
        assertThat(result.course().days().get(29).compare()).isEqualByComparingTo("120.00");
        // November has 30 days; the 31st keeps the sum of the month
        assertThat(result.course().days().get(30).compare()).isEqualByComparingTo("120.00");
    }

    @Test
    void withoutExpensesEverythingIsEmpty() {
        SpendingCalculator.Result result = SpendingCalculator.of(List.of(), List.of(), List.of(OCTOBER), DECEMBER, List.of(),
                LocalDate.of(2026, 12, 6), BigDecimal.ZERO);

        assertThat(result.count()).isZero();
        assertThat(result.average()).isNull();
        assertThat(result.median()).isNull();
        assertThat(result.shareUntil15()).isNull();
        assertThat(result.topWeekday()).isNull();
        assertThat(result.counterparties()).isEmpty();
    }
}
