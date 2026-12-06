package io.github.mirco104.budget.evaluation;

import io.github.mirco104.budget.plan.RhythmUnit;
import java.math.BigDecimal;
import java.util.List;

/**
 * The Plan of the Auswertung (R42, spec section 26): the plan of the month per year and the next 12 months. income is
 * the planned income of the month (P4), fixedShare and budgetShare the parts of it (null without income), budgetCount
 * the number of budgets, monthly and yearly the sums of the categories; amounts without sign, shares in percent with
 * one decimal.
 */
public record PlanYearResponse(
        String month, BigDecimal income, BigDecimal fixedShare, BigDecimal budgetShare, int budgetCount,
        BigDecimal monthly, BigDecimal yearly, List<YearCategory> categories, List<PlannedMonth> forecast) {

    /** A calculation category with expense items: per month, per year and its share of the income (null without). */
    public record YearCategory(
            Long id, String name, String icon, BigDecimal monthly, BigDecimal yearly, BigDecimal share,
            List<YearItem> items) {
    }

    /** An item valid in the month; rhythmUnit null for an item without a fixed date (a budget). */
    public record YearItem(
            long id, String name, BigDecimal amount, RhythmUnit rhythmUnit, Integer rhythmCount, BigDecimal monthly,
            BigDecimal yearly) {
    }

    /** A month of the forecast: the planned income and the planned expenses and saving. */
    public record PlannedMonth(String month, BigDecimal plannedIncome, BigDecimal plannedOut) {
    }
}
