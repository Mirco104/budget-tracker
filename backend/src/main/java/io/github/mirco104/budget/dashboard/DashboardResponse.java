package io.github.mirco104.budget.dashboard;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * Calculated dashboard for one month (spec section 5). Fields without a value are null.
 * difference is the deviation from the target (R5, R6), unplanned is Ē(M) minus the targets and unplannedMinimum
 * Emin(M) minus the targets (R4, decision 36). averageIncome is Ē(M), minimumIncome is Emin(M) and averageExpenses
 * is Ā(M), all over averageIncomeMonths months from averageIncomeFrom to averageIncomeTo (R23), all null (months 0)
 * when no month counts. monthState tells past, current and future
 * months apart (R7). categories[].actual is the expense actual I(k), income[].actual is the net N(k) (R2, R9).
 * expenses.recurring is W, expenses.oneOff is A - W (R10), oneOffFromBudget without what
 * saving goals and reserves paid of it (R90). All amounts are in euros (decision 34).
 */
public record DashboardResponse(
        String month,
        MonthState monthState,
        BigDecimal incomeTotal,
        BigDecimal averageIncome,
        BigDecimal minimumIncome,
        BigDecimal averageExpenses,
        int averageIncomeMonths,
        String averageIncomeFrom,
        String averageIncomeTo,
        Totals expenses,
        BigDecimal unplanned,
        String unplannedLabel,
        BigDecimal unplannedMinimum,
        String unplannedMinimumLabel,
        BigDecimal surplus,
        String surplusLabel,
        List<CategoryLine> categories,
        List<IncomeLine> income,
        SavingCard saving,
        ExpectedCard expected,
        Totals budget,
        List<ReserveMonth> reserves,
        OpenLeftover openLeftover) {

    /** The cards Sparen and Erwartet (section 19, AP 27d) and the leftover to assign (R93); the calculator leaves them empty. */
    public DashboardResponse withCards(SavingCard savingCard, ExpectedCard expectedCard, OpenLeftover leftover) {
        return new DashboardResponse(month, monthState, incomeTotal, averageIncome, minimumIncome, averageExpenses,
                averageIncomeMonths, averageIncomeFrom, averageIncomeTo, expenses, unplanned, unplannedLabel,
                unplannedMinimum, unplannedMinimumLabel, surplus, surplusLabel, categories, income, savingCard,
                expectedCard, budget, reserves, leftover);
    }

    /**
     * R89, R90: the budget lines count the monthly share of a reserve instead of what reserves and saving goals pay; the
     * tiles (expenses, incomeTotal) keep the real bookings (P1). fromSetAside is that paid part of the expenses,
     * variableFromSetAside the part of it that fulfils no term.
     */
    public DashboardResponse withBudget(
            List<CategoryLine> categoryLines, Totals budgetTotals, List<ReserveMonth> reserveMonths,
            BigDecimal fromSetAside, BigDecimal variableFromSetAside) {
        Totals split = new Totals(expenses.target(), expenses.actual(), expenses.difference(), expenses.recurring(),
                expenses.oneOff(), expenses.actual().subtract(fromSetAside), fromSetAside,
                expenses.oneOff().subtract(variableFromSetAside));
        return new DashboardResponse(month, monthState, incomeTotal, averageIncome, minimumIncome, averageExpenses,
                averageIncomeMonths, averageIncomeFrom, averageIncomeTo, split, unplanned, unplannedLabel,
                unplannedMinimum, unplannedMinimumLabel, surplus, surplusLabel, categoryLines, income, saving,
                expected, budgetTotals, reserveMonths, openLeftover);
    }

    /**
     * planned and rate: the planned saving of the month (P9), the rate null without planned income. actual is Gespart
     * (R92) with its lines per saving goal, savings plan and "Ohne Ziel", reserves what was set aside for reserves (R89).
     */
    public record SavingCard(BigDecimal planned, BigDecimal rate, BigDecimal actual, List<SavingLine> lines,
            BigDecimal reserves) {
    }

    public record SavingLine(String name, BigDecimal amount) {
    }

    /** R93: the previous month is still open and something is left of it. */
    public record OpenLeftover(String month, BigDecimal amount) {
    }

    /**
     * R89: a reserve in the month: amount of one payment, monthly what the month set aside, balance the stand before the
     * payments of the month, paid the payments, fromPot what the reserve paid of them and shortfall the rest, which
     * counts in the budget; nextDue is the next term from the month on, due whether it lies in the month.
     */
    public record ReserveMonth(
            long itemId, String name, Long categoryId, BigDecimal amount, BigDecimal monthly, BigDecimal balance,
            boolean due, LocalDate nextDue, BigDecimal paid, BigDecimal fromPot, BigDecimal shortfall, int months) {
    }

    /** P5: terms of the month without a booking yet (expected or missed) and their sum with sign. */
    public record ExpectedCard(int count, BigDecimal total) {
    }


    /** The month compared with the month of today (R7). */
    public enum MonthState {
        PAST, CURRENT, FUTURE
    }

    public record Totals(
            BigDecimal target, BigDecimal actual, BigDecimal difference, BigDecimal recurring, BigDecimal oneOff,
            BigDecimal fromBudget, BigDecimal fromSetAside, BigDecimal oneOffFromBudget) {

        /** Without the split of R90, which only the expenses of the dashboard have. */
        public Totals(BigDecimal target, BigDecimal actual, BigDecimal difference, BigDecimal recurring,
                BigDecimal oneOff) {
            this(target, actual, difference, recurring, oneOff, null, null, null);
        }
    }

    public record CategoryLine(Long id, String name, BigDecimal target, BigDecimal actual, BigDecimal difference) {
    }

    public record IncomeLine(Long id, String name, BigDecimal actual) {
    }
}
