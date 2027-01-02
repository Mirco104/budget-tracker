package io.github.mirco104.budget.evaluation;

import java.math.BigDecimal;
import java.util.List;

/**
 * Rückblick and Kategorien of the Auswertung (R43, R44, R46, spec section 26). months is n, the counted months from
 * the first booking on; requestedMonths the length of the chosen period. averages, totals, previous and plan are null when
 * n is 0. Amounts in euros, shares in percent with one decimal, changes in whole percent.
 */
public record EvaluationResponse(
        String from,
        String to,
        int months,
        int requestedMonths,
        Averages averages,
        Averages totals,
        Comparison previous,
        List<Month> history,
        PlanVsActual plan,
        List<AccountLine> accounts,
        Flows flows,
        List<CategoryLine> income,
        List<CategoryLine> expenses,
        List<Insight> insights) {

    /**
     * Ø per month of each figure (R43), in totals their sum over the counted months (R117); savingRate null without income. setAside is what was set aside for reserves minus
     * what reserves and saving goals paid (R92), with sign: rest = income − expenses − saving − setAside.
     */
    public record Averages(
            BigDecimal income, BigDecimal expenses, BigDecimal fixed, BigDecimal variable, BigDecimal saving,
            BigDecimal setAside, BigDecimal rest, BigDecimal savingRate) {
    }

    /** The months before the period (R43): their averages and the changes in whole percent, null when not defined. */
    public record Comparison(int months, Averages averages, Changes changes) {
    }

    public record Changes(Integer income, Integer expenses, Integer rest) {
    }

    /**
     * A counted month (R43); balance is the sum of the accounts with a balance from the bank at its end (E22, null
     * without one), balanceGap the sum of their gaps between its end and the end of the next month (null without).
     */
    public record Month(
            String month, BigDecimal income, BigDecimal expenses, BigDecimal fixed, BigDecimal variable,
            BigDecimal saving, BigDecimal setAside, BigDecimal rest, BigDecimal balance, BigDecimal balanceGap) {
    }

    /** Plan und Ist per area (R43). */
    public record PlanVsActual(Area income, Area fixed, Area variable, Area saving) {
    }

    /**
     * Ø of the plans of the counted months, Ø actual, months in plan of the rated months (income and saving: only those
     * with a plan, #302), fixed and variable as the budgets see them (R90, like budget of the dashboard), whether the area is missed and by how much.
     */
    public record Area(
            BigDecimal plan, BigDecimal actual, int monthsInPlan, int ratedMonths, boolean missed, BigDecimal difference) {
    }

    /**
     * E22 (R43): an account with its balance before the first counted month, at the end of the last and the change
     * (null without a balance from the bank); statements is the number of its balances, checks the pairs of balances
     * in the period, gaps and gapTotal (without sign, null without a gap) the check; months per counted month.
     */
    public record AccountLine(
            long id, String name, BigDecimal start, BigDecimal end, BigDecimal change, int statements, int checks,
            int gaps, BigDecimal gapTotal, boolean holdings, List<AccountMonth> months) {
    }

    /** E22: an account at the end of a counted month: entered marks a balance from the bank dated in the month. */
    public record AccountMonth(String month, BigDecimal balance, boolean entered, BigDecimal gap) {
    }

    /** The Sankey of the average month (R43): income per category, fixed per category, variable per stage. */
    public record Flows(List<Flow> income, List<Flow> fixed, List<Flow> variable) {
    }

    public record Flow(String name, BigDecimal average, BigDecimal total) {
    }

    /**
     * A calculation category (R34, R46); id null for the bookings without a category. change is the change of the
     * average against the months before; budgetMonths the months whose variable part was within the budget, counted
     * over the monthsWithBudget months with a budget (both null without one), averageBudget the Ø of these budgets.
     */
    public record CategoryLine(
            Long id, String name, String icon, BigDecimal total, BigDecimal average, int monthsWithAmount,
            BigDecimal averageFixed, BigDecimal averageVariable, Integer change, Integer budgetMonths,
            Integer monthsWithBudget, BigDecimal averageBudget, List<CategoryMonth> months) {
    }

    /**
     * The amount of a category in a counted month and its budget (null without one); variable is the variable part the
     * budget has to pay, without what goals and reserves paid (R90).
     */
    public record CategoryMonth(String month, BigDecimal amount, BigDecimal variable, BigDecimal budget) {
    }

    /**
     * A card of "Gut zu wissen" (R44). type names the card; the other fields carry its values (which ones depends on
     * the type, see EvaluationCalculator), so the page only words them.
     */
    public record Insight(
            String type, String label, BigDecimal amount, BigDecimal amount2, BigDecimal share, Integer count,
            Integer count2, String month, String month2, String date, List<String> names) {
    }
}
