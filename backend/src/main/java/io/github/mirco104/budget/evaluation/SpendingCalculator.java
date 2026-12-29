package io.github.mirco104.budget.evaluation;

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
 * Rule R45 from docs/spezifikation.md, section 26: the variable expenses of the counted months for the Auswertung ›
 * Ausgaben. No Spring dependencies; amounts are rounded at the end (scale 2, HALF_UP).
 */
public final class SpendingCalculator {

    /** The counterparties shown on the page. */
    static final int TOP_COUNTERPARTIES = 10;
    /** The largest single expenses shown on the page. */
    static final int LARGEST = 8;
    /** An expense below this amount is a small amount (R44). */
    static final BigDecimal SMALL_LIMIT = new BigDecimal("10.00");
    /** The day "bis zum 15." (R45). */
    static final int MID_MONTH = 15;
    static final String WITHOUT_CATEGORY = "Ohne Kategorie";

    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    /**
     * A variable expense (R45): amount without sign, counterparty already resolved (counterparty, description or
     * "Ohne Gegenseite"), categoryName the calculation category or null without one.
     */
    public record Expense(long id, LocalDate date, BigDecimal amount, String counterparty, String categoryName) {
    }

    /** Sum per weekday, 1 = Monday to 7 = Sunday, share of the total in percent with one decimal. */
    public record Weekday(int day, BigDecimal total, BigDecimal share) {
    }

    /** A counterparty with its number of expenses, sum, sum per month and the category of the most money. */
    public record Counterparty(String name, int count, BigDecimal total, BigDecimal averagePerMonth, String categoryName) {
    }

    /** Day d of the month: the average sum until d over the counted months and the sum of the compare month. */
    public record Day(int day, BigDecimal average, BigDecimal compare) {
    }

    /** The course of the month with the compare month (running: the current month, empty after today). */
    public record Course(String month, boolean running, BigDecimal budgets, List<Day> days) {
    }

    /** Everything of R45; averages, median and shares are null without expenses. */
    public record Result(
            int months, int count, int perMonth, BigDecimal total, BigDecimal average, BigDecimal median,
            List<Weekday> weekdays, Integer topWeekday, BigDecimal shareUntil15, List<Counterparty> counterparties,
            List<Expense> largest, int smallCount, BigDecimal smallTotal, Course course) {
    }

    private SpendingCalculator() {
    }

    /**
     * R45 for the expenses of the counted months; compare is the compare month with its expenses (the current month
     * until today when it is the month of today), budgets the sum of the budgets in its plan (P4). The course stands
     * beside the budgets, so fromBudget and compareExpenses are the expenses without what goals and reserves paid (R90).
     */
    public static Result of(
            List<Expense> expenses, List<Expense> fromBudget, List<YearMonth> months, YearMonth compare,
            List<Expense> compareExpenses, LocalDate today, BigDecimal budgets) {
        int n = months.size();
        int count = expenses.size();
        BigDecimal total = expenses.stream().map(Expense::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal average = count == 0 ? null : total.divide(BigDecimal.valueOf(count), 2, RoundingMode.HALF_UP);
        int perMonth = n == 0 ? 0
                : BigDecimal.valueOf(count).divide(BigDecimal.valueOf(n), 0, RoundingMode.HALF_UP).intValue();

        BigDecimal[] perDay = new BigDecimal[7];
        java.util.Arrays.fill(perDay, BigDecimal.ZERO);
        expenses.forEach(e -> {
            int day = e.date().getDayOfWeek().getValue() - 1;
            perDay[day] = perDay[day].add(e.amount());
        });
        List<Weekday> weekdays = new ArrayList<>();
        Integer topWeekday = null;
        for (int i = 0; i < 7; i++) {
            weekdays.add(new Weekday(i + 1, money(perDay[i]), share(perDay[i], total)));
            if (count > 0 && (topWeekday == null || perDay[i].compareTo(perDay[topWeekday - 1]) > 0)) {
                topWeekday = i + 1;
            }
        }
        BigDecimal untilMid = expenses.stream().filter(e -> e.date().getDayOfMonth() <= MID_MONTH)
                .map(Expense::amount).reduce(BigDecimal.ZERO, BigDecimal::add);

        List<Expense> small = expenses.stream().filter(e -> e.amount().compareTo(SMALL_LIMIT) < 0).toList();
        return new Result(n, count, perMonth, money(total), average, median(expenses), weekdays, topWeekday,
                share(untilMid, total), counterparties(expenses, n), largest(expenses), small.size(),
                money(small.stream().map(Expense::amount).reduce(BigDecimal.ZERO, BigDecimal::add)),
                course(fromBudget, n, compare, compareExpenses, today, budgets));
    }

    /** The counterparties by their sum (then by name), each with the category of the most money (R45). */
    static List<Counterparty> counterparties(List<Expense> expenses, int months) {
        Map<String, List<Expense>> byName = new LinkedHashMap<>();
        expenses.forEach(e -> byName.computeIfAbsent(e.counterparty(), key -> new ArrayList<>()).add(e));
        return byName.entrySet().stream()
                .map(entry -> {
                    BigDecimal sum = entry.getValue().stream().map(Expense::amount)
                            .reduce(BigDecimal.ZERO, BigDecimal::add);
                    Map<String, BigDecimal> perCategory = new LinkedHashMap<>();
                    entry.getValue().forEach(e -> perCategory.merge(
                            e.categoryName() == null ? WITHOUT_CATEGORY : e.categoryName(), e.amount(), BigDecimal::add));
                    String category = perCategory.entrySet().stream()
                            .max(Map.Entry.<String, BigDecimal>comparingByValue())
                            .map(Map.Entry::getKey).orElse(null);
                    return new Counterparty(entry.getKey(), entry.getValue().size(), money(sum),
                            months == 0 ? null : sum.divide(BigDecimal.valueOf(months), 2, RoundingMode.HALF_UP),
                            category);
                })
                .sorted(Comparator.comparing(Counterparty::total).reversed().thenComparing(Counterparty::name))
                .limit(TOP_COUNTERPARTIES)
                .toList();
    }

    /** The largest expenses, the newer one first on a tie. */
    static List<Expense> largest(List<Expense> expenses) {
        return expenses.stream()
                .sorted(Comparator.comparing(Expense::amount).reversed()
                        .thenComparing(Expense::date, Comparator.reverseOrder())
                        .thenComparing(Expense::id, Comparator.reverseOrder()))
                .limit(LARGEST)
                .toList();
    }

    private static BigDecimal median(List<Expense> expenses) {
        if (expenses.isEmpty()) {
            return null;
        }
        List<BigDecimal> sorted = expenses.stream().map(Expense::amount).sorted().toList();
        int middle = sorted.size() / 2;
        if (sorted.size() % 2 == 1) {
            return money(sorted.get(middle));
        }
        return sorted.get(middle - 1).add(sorted.get(middle)).divide(BigDecimal.valueOf(2), 2, RoundingMode.HALF_UP);
    }

    // Ø until day d = sum of the expenses until d over the counted months / n; a shorter month has all its days
    private static Course course(
            List<Expense> expenses, int n, YearMonth compare, List<Expense> compareExpenses, LocalDate today,
            BigDecimal budgets) {
        boolean running = compare.equals(YearMonth.from(today));
        List<Day> days = new ArrayList<>();
        for (int d = 1; d <= 31; d++) {
            int day = d;
            BigDecimal until = expenses.stream().filter(e -> e.date().getDayOfMonth() <= day)
                    .map(Expense::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
            BigDecimal average = n == 0 ? null : until.divide(BigDecimal.valueOf(n), 2, RoundingMode.HALF_UP);
            BigDecimal compared = running && day > today.getDayOfMonth() ? null
                    : money(compareExpenses.stream().filter(e -> e.date().getDayOfMonth() <= day)
                            .map(Expense::amount).reduce(BigDecimal.ZERO, BigDecimal::add));
            days.add(new Day(day, average, compared));
        }
        return new Course(compare.toString(), running, budgets == null ? null : money(budgets), days);
    }

    /** Part of the whole in percent with one decimal, null when the whole is 0. */
    static BigDecimal share(BigDecimal part, BigDecimal whole) {
        if (whole == null || whole.signum() == 0) {
            return null;
        }
        return part.multiply(HUNDRED).divide(whole, 1, RoundingMode.HALF_UP);
    }

    static BigDecimal money(BigDecimal value) {
        return value.setScale(2, RoundingMode.HALF_UP);
    }
}
