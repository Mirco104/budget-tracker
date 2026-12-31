package io.github.mirco104.budget.evaluation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import io.github.mirco104.budget.evaluation.EvaluationCalculator.AccountSpan;
import io.github.mirco104.budget.evaluation.EvaluationCalculator.Booking;
import io.github.mirco104.budget.evaluation.EvaluationCalculator.FixedChange;
import io.github.mirco104.budget.evaluation.EvaluationCalculator.Input;
import io.github.mirco104.budget.evaluation.EvaluationCalculator.PlanMonth;
import io.github.mirco104.budget.evaluation.EvaluationCalculator.Saved;
import io.github.mirco104.budget.bankaccount.AccountBalance;
import io.github.mirco104.budget.evaluation.EvaluationResponse.AccountLine;
import io.github.mirco104.budget.evaluation.EvaluationResponse.AccountMonth;
import io.github.mirco104.budget.evaluation.EvaluationResponse.CategoryLine;
import io.github.mirco104.budget.evaluation.EvaluationResponse.Insight;
import io.github.mirco104.budget.evaluation.EvaluationResponse.Month;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Rules R43, R44 and R46 from docs/spezifikation.md, section 26: Rückblick, Gut zu wissen and Kategorien. */
class EvaluationCalculatorTest {

    private static final YearMonth SEPTEMBER = YearMonth.of(2026, 9);
    private static final YearMonth OCTOBER = YearMonth.of(2026, 10);
    private static final YearMonth NOVEMBER = YearMonth.of(2026, 11);

    private static final long FOOD = 1;
    private static final long HOME = 2;
    private static final long SALARY = 3;

    private static BigDecimal money(String value) {
        return new BigDecimal(value);
    }

    private static Booking booking(String date, String amount, Long category, boolean fix, String counterparty) {
        String name = category == null ? null : category == FOOD ? "Lebensmittel" : category == HOME ? "Wohnen" : "Gehalt";
        return new Booking(LocalDate.parse(date), money(amount), category, name, null, fix, counterparty);
    }

    private static PlanMonth plan(String income, String fixed, String budgets, String saving, String foodBudget) {
        Map<Long, BigDecimal> budgetByCategory = new HashMap<>();
        if (foodBudget != null) {
            budgetByCategory.put(FOOD, money(foodBudget));
        }
        return new PlanMonth(money(income), money(fixed), money(budgets), money(saving), budgetByCategory);
    }

    // October and November 2026: salary 3000, rent 1000 (fix), food variable, saving 200 and 100
    private static List<Booking> bookings() {
        List<Booking> list = new ArrayList<>();
        list.add(booking("2026-10-01", "3000.00", SALARY, true, "Arbeitgeber"));
        list.add(booking("2026-10-02", "-1000.00", HOME, true, "Vermieter"));
        list.add(booking("2026-10-05", "-300.00", FOOD, false, "Supermarkt"));
        list.add(booking("2026-10-06", "-5.00", FOOD, false, "Bäcker"));
        list.add(booking("2026-11-01", "3000.00", SALARY, true, "Arbeitgeber"));
        list.add(booking("2026-11-02", "-1000.00", HOME, true, "Vermieter"));
        list.add(booking("2026-11-05", "-500.00", FOOD, false, "Supermarkt"));
        // A refund lowers the food expenses of November (R2)
        list.add(booking("2026-11-20", "50.00", FOOD, false, "Supermarkt"));
        return list;
    }

    private static Input input(int stage, List<Booking> bookings, YearMonth firstEntry) {
        return new Input(stage, OCTOBER, NOVEMBER, firstEntry, bookings, bookings,
                List.of(new Saved(LocalDate.parse("2026-10-28"), money("200.00")),
                        new Saved(LocalDate.parse("2026-11-28"), money("100.00"))),
                Map.of(), Map.of(),
                Map.of(OCTOBER, plan("3000.00", "1000.00", "400.00", "150.00", "350.00"),
                        NOVEMBER, plan("3000.00", "1000.00", "400.00", "150.00", "400.00")),
                ACCOUNTS,
                List.of());
    }

    private static AccountBalance.Statement statement(String date, String amount) {
        return new AccountBalance.Statement(LocalDate.parse(date), money(amount));
    }

    private static AccountBalance.Entry entry(String date, String amount) {
        return new AccountBalance.Entry(LocalDate.parse(date), money(amount));
    }

    /** E22: a checked account, one without a balance and one with a single balance after the period. */
    private static final List<AccountSpan> ACCOUNTS = List.of(
            new AccountSpan(7, "Girokonto",
                    List.of(statement("2026-11-30", "8600.00"), statement("2026-10-31", "6000.00")),
                    List.of(entry("2026-10-01", "3000.00"), entry("2026-10-02", "-1000.00"),
                            entry("2026-10-20", "-200.00"), entry("2026-11-01", "3000.00"),
                            entry("2026-11-25", "-500.00"))),
            new AccountSpan(8, "Tagesgeld", List.of(), List.of(entry("2026-10-15", "-900.00"))),
            new AccountSpan(9, "Kreditkarte", List.of(statement("2026-12-15", "-300.00")),
                    List.of(entry("2026-11-10", "-50.00"), entry("2026-12-01", "-20.00"))));

    private static EvaluationResponse calculate(Input input) {
        return EvaluationCalculator.calculate(input);
    }

    @Test
    void monthsWithFixedVariableSavedAndRest() {
        EvaluationResponse result = calculate(input(4, bookings(), OCTOBER));

        assertThat(result.months()).isEqualTo(2);
        assertThat(result.history())
                .extracting(Month::month, Month::income, Month::expenses, Month::fixed, Month::variable, Month::saving,
                        Month::rest, Month::balance)
                .containsExactly(
                        tuple("2026-10", money("3000.00"), money("1305.00"), money("1000.00"), money("305.00"),
                                money("200.00"), money("1495.00"), money("5770.00")),
                        tuple("2026-11", money("3000.00"), money("1450.00"), money("1000.00"), money("450.00"),
                                money("100.00"), money("1450.00"), money("8320.00")));
    }

    @Test
    void averagesAndSavingRate() {
        EvaluationResponse result = calculate(input(4, bookings(), OCTOBER));

        EvaluationResponse.Averages averages = result.averages();
        assertThat(averages.income()).isEqualByComparingTo("3000.00");
        assertThat(averages.expenses()).isEqualByComparingTo("1377.50");
        assertThat(averages.fixed()).isEqualByComparingTo("1000.00");
        assertThat(averages.variable()).isEqualByComparingTo("377.50");
        assertThat(averages.saving()).isEqualByComparingTo("150.00");
        assertThat(averages.rest()).isEqualByComparingTo("1472.50");
        // 150 / 3000
        assertThat(averages.savingRate()).isEqualByComparingTo("5.0");
    }

    // R117: the sums of the counted months, exact also where the average is rounded
    @Test
    void totalsOfTheCountedMonths() {
        EvaluationResponse result = calculate(input(3, bookings(), OCTOBER));

        EvaluationResponse.Averages totals = result.totals();
        assertThat(totals.income()).isEqualByComparingTo("6000.00");
        assertThat(totals.expenses()).isEqualByComparingTo("2755.00");
        assertThat(totals.fixed()).isEqualByComparingTo("2000.00");
        assertThat(totals.variable()).isEqualByComparingTo("755.00");
        assertThat(totals.saving()).isEqualByComparingTo("300.00");
        assertThat(totals.rest()).isEqualByComparingTo("2945.00");
        assertThat(totals.savingRate()).isEqualByComparingTo("5.0");
        assertThat(result.flows().income()).extracting(EvaluationResponse.Flow::total).containsExactly(money("6000.00"));
        assertThat(result.flows().fixed()).extracting(EvaluationResponse.Flow::total).containsExactly(money("2000.00"));
        assertThat(result.flows().variable()).extracting(EvaluationResponse.Flow::total)
                .containsExactly(money("800.00"), money("5.00"));
        assertThat(calculate(input(4, bookings(), OCTOBER)).flows().variable())
                .extracting(EvaluationResponse.Flow::total).containsExactly(money("755.00"));
    }

    @Test
    void theFixedPartOfACategoryIsAtMostItsExpenses() {
        // A refund of 900 on the rent: I = 100, V = 1000, fix = min(100, 1000)
        List<Booking> list = new ArrayList<>(bookings());
        list.add(booking("2026-10-15", "900.00", HOME, false, "Vermieter"));

        EvaluationResponse result = calculate(input(4, list, OCTOBER));

        assertThat(result.history().get(0).fixed()).isEqualByComparingTo("100.00");
        assertThat(result.history().get(0).expenses()).isEqualByComparingTo("405.00");
    }

    @Test
    void stageTwoAddsTheVariableSpendingFromTheBalances() {
        Input base = input(2, bookings(), OCTOBER);
        Input stageTwo = new Input(2, base.from(), base.to(), base.firstEntryMonth(), base.bookings(), base.budgetBookings(), base.savings(),
                Map.of(), Map.of(OCTOBER, money("700.00")), base.plans(), base.accounts(), base.fixedChanges());

        EvaluationResponse result = calculate(stageTwo);

        assertThat(result.history().get(0).variable()).isEqualByComparingTo("1005.00");
        assertThat(result.history().get(0).expenses()).isEqualByComparingTo("2005.00");
        // November without a balance counts only its bookings
        assertThat(result.history().get(1).variable()).isEqualByComparingTo("450.00");
    }

    @Test
    void onlyMonthsFromTheFirstEntryCount() {
        EvaluationResponse result = calculate(input(4, bookings(), NOVEMBER));

        assertThat(result.months()).isEqualTo(1);
        assertThat(result.requestedMonths()).isEqualTo(2);
        assertThat(result.history()).extracting(Month::month).containsExactly("2026-11");
        assertThat(result.previous()).isNull();
    }

    @Test
    void comparisonWithTheMonthsBefore() {
        // August and September 2026 are the two months before; September has food 400, August nothing
        List<Booking> list = new ArrayList<>(bookings());
        list.add(booking("2026-08-01", "3000.00", SALARY, true, "Arbeitgeber"));
        list.add(booking("2026-09-01", "3000.00", SALARY, true, "Arbeitgeber"));
        list.add(booking("2026-09-05", "-400.00", FOOD, false, "Supermarkt"));

        EvaluationResponse result = calculate(input(4, list, YearMonth.of(2026, 8)));

        EvaluationResponse.Comparison previous = result.previous();
        assertThat(previous.months()).isEqualTo(2);
        assertThat(previous.averages().income()).isEqualByComparingTo("3000.00");
        assertThat(previous.averages().expenses()).isEqualByComparingTo("200.00");
        assertThat(previous.changes().income()).isZero();
        // (1377.50 - 200) / 200 = 588.75 %
        assertThat(previous.changes().expenses()).isEqualTo(589);
        // Food: 377.50 per month against 200 before
        CategoryLine food = result.expenses().stream().filter(line -> Long.valueOf(FOOD).equals(line.id())).findFirst()
                .orElseThrow();
        assertThat(food.change()).isEqualTo(89);
    }

    @Test
    void noComparisonWhenAMonthBeforeDoesNotCount() {
        EvaluationResponse result = calculate(input(4, bookings(), SEPTEMBER));

        assertThat(result.previous()).isNull();
    }

    @Test
    void planAndActualPerArea() {
        EvaluationResponse result = calculate(input(4, bookings(), OCTOBER));

        EvaluationResponse.PlanVsActual plan = result.plan();
        assertThat(plan.income().plan()).isEqualByComparingTo("3000.00");
        assertThat(plan.income().monthsInPlan()).isEqualTo(2);
        assertThat(plan.income().missed()).isFalse();
        assertThat(plan.fixed().monthsInPlan()).isEqualTo(2);
        // Variable 305 and 450 against budgets 400: one month in plan, Ø 377.50 is below 400
        assertThat(plan.variable().monthsInPlan()).isEqualTo(1);
        assertThat(plan.variable().missed()).isFalse();
        // Saving 200 and 100 against 150: one month, Ø 150 equals the plan
        assertThat(plan.saving().monthsInPlan()).isEqualTo(1);
        assertThat(plan.saving().missed()).isFalse();
    }

    // Ticket #302: a month without a plan would always count as reached
    @Test
    void incomeAndSavingAreRatedOnlyInMonthsWithAPlan() {
        Input input = new Input(4, OCTOBER, NOVEMBER, OCTOBER, bookings(), bookings(),
                List.of(new Saved(LocalDate.parse("2026-11-28"), money("100.00"))), Map.of(), Map.of(),
                Map.of(NOVEMBER, plan("3000.00", "1000.00", "400.00", "150.00", null)), ACCOUNTS, List.of());

        EvaluationResponse.PlanVsActual plan = calculate(input).plan();

        assertThat(plan.income().ratedMonths()).isEqualTo(1);
        assertThat(plan.income().monthsInPlan()).isEqualTo(1);
        assertThat(plan.saving().ratedMonths()).isEqualTo(1);
        assertThat(plan.saving().monthsInPlan()).isZero();
        // Costs against no plan stay rated
        assertThat(plan.fixed().ratedMonths()).isEqualTo(2);
    }

    @Test
    void savingWithoutAnyPlanIsNeverMissed() {
        Input input = new Input(4, OCTOBER, NOVEMBER, OCTOBER, bookings(), bookings(),
                List.of(new Saved(LocalDate.parse("2026-10-28"), money("-600.00"))), Map.of(), Map.of(), Map.of(), ACCOUNTS, List.of());

        EvaluationResponse.Area saving = calculate(input).plan().saving();

        assertThat(saving.actual()).isEqualByComparingTo("-300.00");
        assertThat(saving.ratedMonths()).isZero();
        assertThat(saving.missed()).isFalse();
    }

    @Test
    void aMissedAreaHasItsDifference() {
        List<Booking> list = new ArrayList<>(bookings());
        list.add(booking("2026-10-25", "-300.00", FOOD, false, "Supermarkt"));

        EvaluationResponse result = calculate(input(4, list, OCTOBER));

        // Ø variable (605 + 450) / 2 = 527.50 against 400
        assertThat(result.plan().variable().missed()).isTrue();
        assertThat(result.plan().variable().difference()).isEqualByComparingTo("127.50");
    }

    @Test
    void categoriesWithFixedVariableBudgetAndMonths() {
        EvaluationResponse result = calculate(input(4, bookings(), OCTOBER));

        assertThat(result.expenses())
                .extracting(CategoryLine::name, CategoryLine::total, CategoryLine::average,
                        CategoryLine::averageFixed, CategoryLine::averageVariable)
                .containsExactly(
                        tuple("Wohnen", money("2000.00"), money("1000.00"), money("1000.00"), money("0.00")),
                        tuple("Lebensmittel", money("755.00"), money("377.50"), money("0.00"), money("377.50")));
        CategoryLine food = result.expenses().get(1);
        // 305 ≤ 350 in October, 450 > 400 in November
        assertThat(food.budgetMonths()).isEqualTo(1);
        assertThat(food.monthsWithBudget()).isEqualTo(2);
        assertThat(food.averageBudget()).isEqualByComparingTo("375.00");
        assertThat(food.months())
                .extracting(EvaluationResponse.CategoryMonth::month, EvaluationResponse.CategoryMonth::amount,
                        EvaluationResponse.CategoryMonth::budget)
                .containsExactly(tuple("2026-10", money("305.00"), money("350.00")),
                        tuple("2026-11", money("450.00"), money("400.00")));
        assertThat(result.expenses().get(0).budgetMonths()).isNull();
        assertThat(result.income()).extracting(CategoryLine::name, CategoryLine::average)
                .containsExactly(tuple("Gehalt", money("3000.00")));
    }

    @Test
    void bookingsWithoutCategoryHaveTheirOwnLine() {
        List<Booking> list = new ArrayList<>(bookings());
        list.add(booking("2026-10-09", "-30.00", null, false, "Kartenzahlung"));

        EvaluationResponse result = calculate(input(4, list, OCTOBER));

        assertThat(result.expenses()).extracting(CategoryLine::id, CategoryLine::name)
                .contains(tuple(null, "Ohne Kategorie"));
    }

    @Test
    void accountsCountBackFromTheNearestBalance() {
        EvaluationResponse result = calculate(input(4, bookings(), OCTOBER));

        // E22: Girokonto back from 6000 on 31.10., the gap of +100 lies after it; Tagesgeld has no balance and does
        // not count; Kreditkarte back from its only balance after the period, not checked
        assertThat(result.accounts()).extracting(AccountLine::name, AccountLine::start, AccountLine::end,
                        AccountLine::change, AccountLine::statements, AccountLine::checks, AccountLine::gaps,
                        AccountLine::gapTotal)
                .containsExactly(
                        tuple("Girokonto", money("4200.00"), money("8600.00"), money("4400.00"), 2, 1, 1,
                                money("100.00")),
                        tuple("Tagesgeld", null, null, null, 0, 0, 0, null),
                        tuple("Kreditkarte", money("-230.00"), money("-280.00"), money("-50.00"), 1, 0, 0, null));
        assertThat(result.accounts().get(0).months())
                .extracting(AccountMonth::month, AccountMonth::balance, AccountMonth::entered, AccountMonth::gap)
                .containsExactly(tuple("2026-10", money("6000.00"), true, money("100.00")),
                        tuple("2026-11", money("8600.00"), true, null));
        assertThat(result.accounts().get(1).months()).extracting(AccountMonth::balance).containsOnlyNulls();
        assertThat(result.history()).extracting(Month::balanceGap).containsExactly(money("100.00"), null);
    }

    @Test
    void gapsOfOneSectionAddUpAndCountWithoutSign() {
        AccountSpan two = new AccountSpan(7, "Girokonto",
                List.of(statement("2026-10-31", "100.00"), statement("2026-11-10", "150.00"),
                        statement("2026-11-20", "130.00")),
                List.of());
        Input base = input(4, bookings(), OCTOBER);
        Input withGaps = new Input(4, base.from(), base.to(), base.firstEntryMonth(), base.bookings(), base.budgetBookings(), base.savings(),
                base.setAside(), base.variableFromBalance(), base.plans(), List.of(two), base.fixedChanges());

        EvaluationResponse result = calculate(withGaps);

        assertThat(result.accounts()).extracting(AccountLine::checks, AccountLine::gaps, AccountLine::gapTotal)
                .containsExactly(tuple(2, 2, money("70.00")));
        // +50 after 31.10. and -20 after 10.11. both lie between the ends of October and November
        assertThat(result.history()).extracting(Month::balanceGap).containsExactly(money("30.00"), null);
    }

    /** R37: without a category a refund is income and lowers no expense, as on the overview. */
    @Test
    void bookingsWithoutCategoryCountByTheirSign() {
        EvaluationResponse result = calculate(input(3, List.of(booking("2026-10-01", "2000.00", null, false, null),
                booking("2026-10-04", "-300.00", null, false, "Laden"), booking("2026-10-06", "25.00", null, false, null)),
                OCTOBER));

        assertThat(result.history().get(0)).extracting(Month::income, Month::expenses, Month::variable)
                .containsExactly(money("2025.00"), money("300.00"), money("300.00"));
    }

    /** R43 (decision 153): what the holdings bought is neither a gap nor a check. */
    @Test
    void thePurchasesOfHoldingsAreNoGap() {
        AccountSpan depot = new AccountSpan(7, "Depot A",
                List.of(new AccountBalance.Statement(LocalDate.parse("2026-10-10"), money("0.00"), AccountBalance.Holdings.SAME_DAY),
                        new AccountBalance.Statement(LocalDate.parse("2026-11-10"), money("0.00"), AccountBalance.Holdings.SAME_DAY)),
                List.of(entry("2026-09-05", "200.00"), entry("2026-10-05", "200.00"), entry("2026-10-20", "200.00")));
        Input base = input(4, bookings(), OCTOBER);
        EvaluationResponse result = calculate(new Input(4, base.from(), base.to(), base.firstEntryMonth(),
                base.bookings(), base.budgetBookings(), base.savings(), base.setAside(), base.variableFromBalance(), base.plans(), List.of(depot),
                base.fixedChanges()));

        // 200 at the end of September + 200 - 400 into the assets + 200, then again into the assets
        assertThat(result.accounts()).extracting(AccountLine::start, AccountLine::end, AccountLine::checks,
                AccountLine::gaps, AccountLine::gapTotal, AccountLine::holdings)
                .containsExactly(tuple(money("200.00"), money("0.00"), 0, 0, null, true));
        assertThat(result.accounts().get(0).months()).extracting(AccountMonth::balance, AccountMonth::gap)
                .containsExactly(tuple(money("200.00"), null), tuple(money("0.00"), null));
    }

    @Test
    void withoutAnyBalanceTheMonthsHaveNoSum() {
        Input base = input(4, bookings(), OCTOBER);
        Input none = new Input(4, base.from(), base.to(), base.firstEntryMonth(), base.bookings(), base.budgetBookings(), base.savings(),
                base.setAside(), base.variableFromBalance(), base.plans(), List.of(ACCOUNTS.get(1)), base.fixedChanges());

        assertThat(calculate(none).history()).extracting(Month::balance).containsOnlyNulls();
    }

    // R92: what reserves got minus what reserves and saving goals paid lies between the saving and what is left
    @Test
    void theRestLeavesOutWhatWasSetAside() {
        Input base = input(4, bookings(), OCTOBER);
        Input with = new Input(4, base.from(), base.to(), base.firstEntryMonth(), base.bookings(), base.budgetBookings(), base.savings(),
                Map.of(OCTOBER, money("40.00"), NOVEMBER, money("-440.00")), base.variableFromBalance(), base.plans(),
                base.accounts(), base.fixedChanges());

        EvaluationResponse before = calculate(base);
        EvaluationResponse after = calculate(with);

        assertThat(after.history().get(0).rest()).isEqualByComparingTo(before.history().get(0).rest().subtract(money("40.00")));
        assertThat(after.history().get(1).rest()).isEqualByComparingTo(before.history().get(1).rest().add(money("440.00")));
        assertThat(after.averages().setAside()).isEqualByComparingTo("-200.00");
        assertThat(after.averages().savingRate()).isEqualByComparingTo(before.averages().savingRate());
    }

    @Test
    void flowsForTheSankey() {
        EvaluationResponse result = calculate(input(3, bookings(), OCTOBER));

        EvaluationResponse.Flows flows = result.flows();
        assertThat(flows.income()).extracting(EvaluationResponse.Flow::name, EvaluationResponse.Flow::average)
                .containsExactly(tuple("Gehalt", money("3000.00")));
        assertThat(flows.fixed()).extracting(EvaluationResponse.Flow::name, EvaluationResponse.Flow::average)
                .containsExactly(tuple("Wohnen", money("1000.00")));
        // Stage 3: the variable costs by counterparty (gross), the rest up to Ø variable as "Weitere Gegenseiten"
        assertThat(flows.variable()).extracting(EvaluationResponse.Flow::name, EvaluationResponse.Flow::average)
                .containsExactly(tuple("Supermarkt", money("400.00")), tuple("Bäcker", money("2.50")));
    }

    @Test
    void variableFlowsByCategoryInStageFour() {
        EvaluationResponse result = calculate(input(4, bookings(), OCTOBER));

        assertThat(result.flows().variable()).extracting(EvaluationResponse.Flow::name)
                .containsExactly("Lebensmittel");
    }

    @Test
    void variableFlowsAreEmptyInStageTwo() {
        EvaluationResponse result = calculate(input(2, bookings(), OCTOBER));

        assertThat(result.flows().variable()).isEmpty();
    }

    private static Insight insight(EvaluationResponse result, String type) {
        return result.insights().stream().filter(i -> i.type().equals(type)).findFirst().orElse(null);
    }

    @Test
    void insightsOfStageTwo() {
        Input base = input(2, bookings(), OCTOBER);
        Input withChange = new Input(2, base.from(), base.to(), base.firstEntryMonth(), base.bookings(), base.budgetBookings(),
                base.savings(), base.setAside(), base.variableFromBalance(), base.plans(), base.accounts(),
                List.of(new FixedChange("Miete", money("950.00"), money("1000.00")),
                        new FixedChange("Musik-Abo", BigDecimal.ZERO, money("13.00")),
                        new FixedChange("Zeitung", money("20.00"), BigDecimal.ZERO),
                        // Two items of the same name count as one line
                        new FixedChange("Handy", BigDecimal.ZERO, money("8.00")),
                        new FixedChange("Handy", BigDecimal.ZERO, money("8.00")),
                        new FixedChange("Strom", BigDecimal.ZERO, money("5.00"))));

        EvaluationResponse result = calculate(withChange);

        assertThat(result.insights()).extracting(Insight::type).containsExactly(
                "SAVING_RATE", "FIXED_SHARE", "MOST_EXPENSIVE_MONTH", "FIXED_INCREASE", "VARIABLE_VS_BUDGETS");
        Insight saving = insight(result, "SAVING_RATE");
        assertThat(saving.share()).isEqualByComparingTo("5.0");
        assertThat(saving.count()).isEqualTo(2);
        assertThat(saving.amount2()).isEqualByComparingTo("300.00");
        Insight expensive = insight(result, "MOST_EXPENSIVE_MONTH");
        assertThat(expensive.month()).isEqualTo("2026-11");
        assertThat(expensive.month2()).isEqualTo("2026-10");
        Insight increase = insight(result, "FIXED_INCREASE");
        // 1034 - 970
        assertThat(increase.amount()).isEqualByComparingTo("64.00");
        assertThat(increase.amount2()).isEqualByComparingTo("768.00");
        // E21: the three that rose most (Miete +50, Handy +16, Musik-Abo +13) and how many rose in all
        assertThat(increase.names()).containsExactly("Miete", "Handy", "Musik-Abo");
        assertThat(increase.count()).isEqualTo(4);
        Insight variable = insight(result, "VARIABLE_VS_BUDGETS");
        // 377.50 / 400
        assertThat(variable.share()).isEqualByComparingTo("94.4");
        assertThat(variable.count()).isEqualTo(1);
    }

    @Test
    void insightsOfStageThreeFromTheVariableExpenses() {
        EvaluationResponse result = calculate(input(3, bookings(), OCTOBER));

        assertThat(result.insights()).extracting(Insight::type).containsExactly(
                "SAVING_RATE", "FIXED_SHARE", "MOST_EXPENSIVE_MONTH", "LARGEST_EXPENSE", "TOP_COUNTERPARTY",
                "SMALL_AMOUNTS");
        Insight largest = insight(result, "LARGEST_EXPENSE");
        assertThat(largest.amount()).isEqualByComparingTo("500.00");
        assertThat(largest.label()).isEqualTo("Supermarkt");
        assertThat(largest.date()).isEqualTo("2026-11-05");
        Insight top = insight(result, "TOP_COUNTERPARTY");
        assertThat(top.label()).isEqualTo("Supermarkt");
        assertThat(top.count()).isEqualTo(2);
        Insight small = insight(result, "SMALL_AMOUNTS");
        assertThat(small.count()).isEqualTo(1);
        assertThat(small.amount()).isEqualByComparingTo("5.00");
        assertThat(small.amount2()).isEqualByComparingTo("2.50");
    }

    @Test
    void insightsOfStageFourWithBudgetAndChange() {
        List<Booking> list = new ArrayList<>(bookings());
        list.add(booking("2026-08-01", "3000.00", SALARY, true, "Arbeitgeber"));
        list.add(booking("2026-09-01", "3000.00", SALARY, true, "Arbeitgeber"));
        list.add(booking("2026-09-05", "-400.00", FOOD, false, "Supermarkt"));
        list.add(booking("2026-08-02", "-1000.00", HOME, true, "Vermieter"));
        list.add(booking("2026-09-02", "-1000.00", HOME, true, "Vermieter"));

        EvaluationResponse result = calculate(input(4, list, YearMonth.of(2026, 8)));

        Insight change = insight(result, "BIGGEST_CHANGE");
        assertThat(change.label()).isEqualTo("Lebensmittel");
        assertThat(change.amount()).isEqualByComparingTo("177.50");
        Insight budget = insight(result, "BUDGET_MISSED_MOST");
        assertThat(budget.label()).isEqualTo("Lebensmittel");
        assertThat(budget.count()).isEqualTo(1);
        assertThat(budget.count2()).isEqualTo(2);
    }

    @Test
    void withoutCountedMonthsEverythingIsEmpty() {
        EvaluationResponse result = calculate(input(4, List.of(), null));

        assertThat(result.months()).isZero();
        assertThat(result.history()).isEmpty();
        assertThat(result.averages()).isNull();
        assertThat(result.insights()).isEmpty();
    }

    // Decision 191: a goal paid 400 of the 500 in November; only the comparisons leave it out
    @Test
    void theComparisonsWithTheBudgetsUseTheRest() {
        for (int stage : new int[] {2, 4}) {
            Input base = input(stage, bookings(), OCTOBER);
            List<Booking> rest = new ArrayList<>(bookings());
            rest.set(6, booking("2026-11-05", "-100.00", FOOD, false, "Supermarkt"));
            Input paid = new Input(stage, base.from(), base.to(), base.firstEntryMonth(), base.bookings(), rest,
                    base.savings(), base.setAside(), base.variableFromBalance(), base.plans(), base.accounts(),
                    base.fixedChanges());

            EvaluationResponse result = calculate(paid);

            // (305 + 50) / 2 instead of (305 + 450) / 2
            assertThat(result.plan().variable().actual()).isEqualByComparingTo("177.50");
            assertThat(result.plan().variable().monthsInPlan()).isEqualTo(2);
            assertThat(result.averages().variable()).isEqualByComparingTo("377.50");
            CategoryLine food = result.expenses().stream().filter(l -> Long.valueOf(FOOD).equals(l.id())).findFirst().orElseThrow();
            assertThat(food.budgetMonths()).isEqualTo(2);
            assertThat(food.averageVariable()).isEqualByComparingTo("377.50");
            if (stage == 2) {
                assertThat(result.insights()).filteredOn(i -> i.type().equals("VARIABLE_VS_BUDGETS"))
                        .extracting(Insight::amount).containsExactly(money("177.50"));
            }
        }
    }
}
