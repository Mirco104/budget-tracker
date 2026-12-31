package io.github.mirco104.budget.evaluation;

import io.github.mirco104.budget.bankaccount.AccountBalance;
import io.github.mirco104.budget.evaluation.EvaluationResponse.AccountLine;
import io.github.mirco104.budget.evaluation.EvaluationResponse.AccountMonth;
import io.github.mirco104.budget.evaluation.EvaluationResponse.Area;
import io.github.mirco104.budget.evaluation.EvaluationResponse.Averages;
import io.github.mirco104.budget.evaluation.EvaluationResponse.CategoryLine;
import io.github.mirco104.budget.evaluation.EvaluationResponse.CategoryMonth;
import io.github.mirco104.budget.evaluation.EvaluationResponse.Changes;
import io.github.mirco104.budget.evaluation.EvaluationResponse.Comparison;
import io.github.mirco104.budget.evaluation.EvaluationResponse.Flow;
import io.github.mirco104.budget.evaluation.EvaluationResponse.Flows;
import io.github.mirco104.budget.evaluation.EvaluationResponse.Insight;
import io.github.mirco104.budget.evaluation.EvaluationResponse.Month;
import io.github.mirco104.budget.evaluation.EvaluationResponse.PlanVsActual;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.AbstractMap.SimpleEntry;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Stream;

/**
 * Rules R43, R44 and R46 from docs/spezifikation.md, section 26: the Rückblick with its comparison, Plan und Ist,
 * Sankey flows and "Gut zu wissen", and the categories with fixed and variable parts and budgets. No Spring
 * dependencies; averages are rounded at the end (scale 2, HALF_UP).
 */
public final class EvaluationCalculator {

    static final String WITHOUT_CATEGORY = "Ohne Kategorie";
    /** Stage 3: the counterparties of the Sankey (R45). */
    static final int SANKEY_COUNTERPARTIES = 6;
    static final String MORE_COUNTERPARTIES = "Weitere Gegenseiten";
    /** An area is missed by more than half a euro (R43). */
    private static final BigDecimal TOLERANCE = new BigDecimal("0.50");
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    /**
     * A counted booking (P1, no transfer, no saving): amount with sign (R11), categoryId the calculation category
     * (R32, null without one), fix when it fulfils a term (P5), counterparty already resolved (R45).
     */
    public record Booking(
            LocalDate date, BigDecimal amount, Long categoryId, String categoryName, String icon, boolean fix,
            String counterparty) {
    }

    /** What was saved at once (R92), with sign. */
    public record Saved(LocalDate date, BigDecimal amount) {
    }

    /** The plan valid in a month (P3, P4): sums of the groups and the budgets per calculation category. */
    public record PlanMonth(
            BigDecimal income, BigDecimal fixed, BigDecimal budgets, BigDecimal saving,
            Map<Long, BigDecimal> budgetByCategory) {

        static final PlanMonth EMPTY = new PlanMonth(BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                BigDecimal.ZERO, Map.of());
    }

    /** E22 (R43): an account that is not archived with its balances from the bank and all its bookings. */
    public record AccountSpan(
            long id, String name, List<AccountBalance.Statement> statements, List<AccountBalance.Entry> entries) {
    }

    /** A fixed item with its monthly share in the plan of the first and of the last counted month (R44). */
    public record FixedChange(String name, BigDecimal before, BigDecimal after) {
    }

    /**
     * Everything the rules need. budgetBookings are the bookings as the budgets see them (R90): without what goals and
     * reserves paid, with the shares set aside for reserves as fixed expenses. bookings and savings cover the period and the months before it (for the
     * comparison); setAside is what reserves got in a month minus what reserves and saving goals paid (R92);
     * variableFromBalance is R36 per month (stage 2 only); plans per counted month.
     */
    public record Input(
            int stage, YearMonth from, YearMonth to, YearMonth firstEntryMonth, List<Booking> bookings,
            List<Booking> budgetBookings,
            List<Saved> savings, Map<YearMonth, BigDecimal> setAside, Map<YearMonth, BigDecimal> variableFromBalance,
            Map<YearMonth, PlanMonth> plans,
            List<AccountSpan> accounts, List<FixedChange> fixedChanges) {
    }

    /** One month calculated from the bookings (R43): per category its expenses, fixed part and income. */
    private record MonthData(
            YearMonth month, BigDecimal income, BigDecimal expenses, BigDecimal fixed, BigDecimal variable,
            BigDecimal saving, BigDecimal setAside, Map<Long, BigDecimal> expenseByCategory, Map<Long, BigDecimal> fixedByCategory,
            Map<Long, BigDecimal> incomeByCategory) {

        // R92: Übrig
        BigDecimal rest() {
            return income.subtract(expenses).subtract(saving).subtract(setAside);
        }
    }

    private EvaluationCalculator() {
    }

    /** R43, R44, R46 for the period from to to (both included). */
    public static EvaluationResponse calculate(Input input) {
        int requested = (int) ChronoUnit.MONTHS.between(input.from(), input.to()) + 1;
        List<YearMonth> counted = countedMonths(input.from(), input.to(), input.firstEntryMonth());
        int n = counted.size();
        if (n == 0) {
            return new EvaluationResponse(input.from().toString(), input.to().toString(), 0, requested, null, null, null,
                    List.of(), null, List.of(), new Flows(List.of(), List.of(), List.of()), List.of(), List.of(),
                    List.of());
        }
        Names names = new Names(input.bookings());
        List<MonthData> months = counted.stream().map(month -> monthData(input, month)).toList();
        // Every comparison with the plan, as on the Übersicht (decision 191)
        List<MonthData> budgetMonths = counted.stream().map(month -> monthData(input, input.budgetBookings(), month)).toList();
        Averages averages = averages(months);

        YearMonth previousFrom = input.from().minusMonths(requested);
        List<MonthData> previousMonths = input.firstEntryMonth() != null
                && !previousFrom.isBefore(input.firstEntryMonth())
                ? Stream.iterate(previousFrom, m -> m.isBefore(input.from()), m -> m.plusMonths(1))
                        .map(month -> monthData(input, month)).toList()
                : null;
        Averages previousAverages = previousMonths == null ? null : averages(previousMonths);
        Comparison previous = previousAverages == null ? null : new Comparison(previousMonths.size(), previousAverages,
                new Changes(change(averages.income(), previousAverages.income()),
                        change(averages.expenses(), previousAverages.expenses()),
                        change(averages.rest(), previousAverages.rest())));

        List<AccountLine> accounts = accountLines(input.accounts(), counted);
        List<Month> history = new ArrayList<>();
        for (int i = 0; i < months.size(); i++) {
            MonthData m = months.get(i);
            int index = i;
            List<AccountMonth> ofMonth = accounts.stream().filter(a -> a.statements() > 0)
                    .map(a -> a.months().get(index)).toList();
            BigDecimal balance = ofMonth.isEmpty() ? null
                    : ofMonth.stream().map(AccountMonth::balance).reduce(BigDecimal.ZERO, BigDecimal::add);
            BigDecimal gap = ofMonth.stream().map(AccountMonth::gap).filter(Objects::nonNull)
                    .reduce(BigDecimal::add).orElse(null);
            history.add(new Month(m.month().toString(), money(m.income()), money(m.expenses()), money(m.fixed()),
                    money(m.variable()), money(m.saving()), money(m.setAside()), money(m.rest()), balance == null ? null : money(balance),
                    gap == null ? null : money(gap)));
        }
        PlanVsActual plan = planVsActual(input, months, budgetMonths, averages);

        List<CategoryLine> expenseLines = expenseLines(input, months, budgetMonths, previousMonths, names);
        List<CategoryLine> incomeLines = incomeLines(months, previousMonths, names);
        List<SpendingCalculator.Expense> variableExpenses = variableExpenses(input.bookings(), counted);
        Flows flows = flows(input.stage(), incomeLines, expenseLines, averages, variableExpenses, months);
        List<Insight> insights = insights(input, months, averages, plan, expenseLines, previous, variableExpenses);
        return new EvaluationResponse(input.from().toString(), input.to().toString(), n, requested, averages,
                totals(months, averages), previous, history, plan, accounts, flows, incomeLines, expenseLines, insights);
    }

    /** R14: the months of the period from the month of the first booking on. */
    static List<YearMonth> countedMonths(YearMonth from, YearMonth to, YearMonth firstEntryMonth) {
        if (firstEntryMonth == null) {
            return List.of();
        }
        YearMonth first = firstEntryMonth.isAfter(from) ? firstEntryMonth : from;
        List<YearMonth> months = new ArrayList<>();
        for (YearMonth m = first; !m.isAfter(to); m = m.plusMonths(1)) {
            months.add(m);
        }
        return months;
    }

    /** R45: the variable expenses of the counted months, amounts without sign. */
    static List<SpendingCalculator.Expense> variableExpenses(List<Booking> bookings, List<YearMonth> months) {
        Set<YearMonth> counted = new LinkedHashSet<>(months);
        List<SpendingCalculator.Expense> expenses = new ArrayList<>();
        long id = 0;
        for (Booking b : bookings) {
            if (b.amount().signum() < 0 && !b.fix() && counted.contains(YearMonth.from(b.date()))) {
                expenses.add(new SpendingCalculator.Expense(++id, b.date(), b.amount().negate(), b.counterparty(),
                        b.categoryName()));
            }
        }
        return expenses;
    }

    // R43: E and A from the net per calculation category (R2), the fixed part min(I(k), V(k)), stage 2 with R36
    private static MonthData monthData(Input input, YearMonth month) {
        return monthData(input, input.bookings(), month);
    }

    private static MonthData monthData(Input input, List<Booking> bookings, YearMonth month) {
        Map<Long, BigDecimal> nets = new LinkedHashMap<>();
        Map<Long, BigDecimal> fixedSpent = new HashMap<>();
        // R37: without a category every booking counts by its sign, nothing is netted
        List<Map.Entry<Long, BigDecimal>> counted = new ArrayList<>();
        BigDecimal incomeWithout = BigDecimal.ZERO;
        BigDecimal expensesWithout = BigDecimal.ZERO;
        for (Booking b : bookings) {
            if (!YearMonth.from(b.date()).equals(month)) {
                continue;
            }
            if (b.categoryId() != null) {
                nets.merge(b.categoryId(), b.amount(), BigDecimal::add);
            } else if (b.amount().signum() > 0) {
                incomeWithout = incomeWithout.add(b.amount());
            } else {
                expensesWithout = expensesWithout.add(b.amount());
            }
            if (b.fix() && b.amount().signum() < 0) {
                fixedSpent.merge(b.categoryId(), b.amount().negate(), BigDecimal::add);
            }
        }
        counted.addAll(nets.entrySet());
        counted.add(new SimpleEntry<>(null, incomeWithout));
        counted.add(new SimpleEntry<>(null, expensesWithout));
        Map<Long, BigDecimal> expenseByCategory = new LinkedHashMap<>();
        Map<Long, BigDecimal> fixedByCategory = new LinkedHashMap<>();
        Map<Long, BigDecimal> incomeByCategory = new LinkedHashMap<>();
        BigDecimal income = BigDecimal.ZERO;
        BigDecimal expenses = BigDecimal.ZERO;
        BigDecimal fixed = BigDecimal.ZERO;
        for (Map.Entry<Long, BigDecimal> net : counted) {
            if (net.getValue().signum() > 0) {
                incomeByCategory.put(net.getKey(), net.getValue());
                income = income.add(net.getValue());
            } else if (net.getValue().signum() < 0) {
                BigDecimal spent = net.getValue().negate();
                BigDecimal fixedPart = spent.min(fixedSpent.getOrDefault(net.getKey(), BigDecimal.ZERO));
                expenseByCategory.put(net.getKey(), spent);
                fixedByCategory.put(net.getKey(), fixedPart);
                expenses = expenses.add(spent);
                fixed = fixed.add(fixedPart);
            }
        }
        BigDecimal variable = expenses.subtract(fixed);
        if (input.stage() == 2) {
            BigDecimal fromBalance = input.variableFromBalance().getOrDefault(month, BigDecimal.ZERO);
            variable = variable.add(fromBalance);
            expenses = expenses.add(fromBalance);
        }
        BigDecimal saving = input.savings().stream()
                .filter(s -> YearMonth.from(s.date()).equals(month))
                .map(Saved::amount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        return new MonthData(month, income, expenses, fixed, variable, saving,
                input.setAside().getOrDefault(month, BigDecimal.ZERO), expenseByCategory, fixedByCategory,
                incomeByCategory);
    }

    private static Averages averages(List<MonthData> months) {
        int n = months.size();
        BigDecimal income = average(months, MonthData::income, n);
        BigDecimal saving = average(months, MonthData::saving, n);
        BigDecimal incomeSum = sum(months, MonthData::income);
        return new Averages(income, average(months, MonthData::expenses, n), average(months, MonthData::fixed, n),
                average(months, MonthData::variable, n), saving,
                average(months, MonthData::setAside, n), average(months, MonthData::rest, n),
                SpendingCalculator.share(sum(months, MonthData::saving), incomeSum.signum() > 0 ? incomeSum : null));
    }

    /** R117: the same figures as sums over the counted months. */
    private static Averages totals(List<MonthData> months, Averages averages) {
        return new Averages(money(sum(months, MonthData::income)), money(sum(months, MonthData::expenses)),
                money(sum(months, MonthData::fixed)), money(sum(months, MonthData::variable)),
                money(sum(months, MonthData::saving)), money(sum(months, MonthData::setAside)),
                money(sum(months, MonthData::rest)), averages.savingRate());
    }

    // R43: every month against the plan valid in it; the bar shows the Ø of these plans
    private static PlanVsActual planVsActual(Input input, List<MonthData> months, List<MonthData> budgetMonths,
            Averages averages) {
        int n = months.size();
        Function<MonthData, PlanMonth> planOf = m -> input.plans().getOrDefault(m.month(), PlanMonth.EMPTY);
        BigDecimal planIncome = average(months, m -> planOf.apply(m).income(), n);
        BigDecimal planFixed = average(months, m -> planOf.apply(m).fixed(), n);
        BigDecimal planBudgets = average(months, m -> planOf.apply(m).budgets(), n);
        BigDecimal planSaving = average(months, m -> planOf.apply(m).saving(), n);
        return new PlanVsActual(
                target(planIncome, averages.income(), months, MonthData::income, m -> planOf.apply(m).income()),
                area(planFixed, average(budgetMonths, MonthData::fixed, n),
                        (int) budgetMonths.stream().filter(m -> m.fixed().compareTo(planOf.apply(m).fixed()) <= 0).count(), n, false),
                area(planBudgets, average(budgetMonths, MonthData::variable, n),
                        (int) budgetMonths.stream().filter(m -> m.variable().compareTo(planOf.apply(m).budgets()) <= 0).count(), n, false),
                target(planSaving, averages.saving(), months, MonthData::saving, m -> planOf.apply(m).saving()));
    }

    // Income and saving reach their plan; a month without one is not rated, it would always count as reached (#302)
    private static Area target(BigDecimal plan, BigDecimal actual, List<MonthData> months,
            Function<MonthData, BigDecimal> actualOf, Function<MonthData, BigDecimal> planOf) {
        List<MonthData> planned = months.stream().filter(m -> planOf.apply(m).signum() > 0).toList();
        return area(plan, actual,
                (int) planned.stream().filter(m -> actualOf.apply(m).compareTo(planOf.apply(m)) >= 0).count(),
                planned.size(), true);
    }

    // Income and saving are missed below the plan, fixed and variable costs above it
    private static Area area(BigDecimal plan, BigDecimal actual, int monthsInPlan, int ratedMonths,
            boolean higherIsBetter) {
        BigDecimal difference = actual.subtract(plan).abs();
        boolean missed = ratedMonths > 0 && difference.compareTo(TOLERANCE) > 0
                && (higherIsBetter ? actual.compareTo(plan) < 0 : actual.compareTo(plan) > 0);
        return new Area(plan, actual, monthsInPlan, ratedMonths, missed, money(difference));
    }

    // R34, R46: the expense categories with their parts, change, budget months and months
    private static List<CategoryLine> expenseLines(
            Input input, List<MonthData> months, List<MonthData> budgetViews, List<MonthData> previousMonths,
            Names names) {
        int n = months.size();
        Set<Long> ids = new LinkedHashSet<>();
        months.forEach(m -> ids.addAll(m.expenseByCategory().keySet()));
        List<CategoryLine> lines = new ArrayList<>();
        for (Long id : ids) {
            BigDecimal total = sum(months, m -> m.expenseByCategory().getOrDefault(id, BigDecimal.ZERO));
            if (total.signum() <= 0) {
                continue;
            }
            BigDecimal fixedTotal = sum(months, m -> m.fixedByCategory().getOrDefault(id, BigDecimal.ZERO));
            int withAmount = (int) months.stream().filter(m -> m.expenseByCategory().containsKey(id)).count();
            List<CategoryMonth> perMonth = new ArrayList<>();
            int budgetMonths = 0;
            int withBudget = 0;
            BigDecimal budgetSum = BigDecimal.ZERO;
            for (int i = 0; i < n; i++) {
                MonthData m = months.get(i);
                BigDecimal amount = m.expenseByCategory().getOrDefault(id, BigDecimal.ZERO);
                MonthData view = budgetViews.get(i);
                BigDecimal variablePart = view.expenseByCategory().getOrDefault(id, BigDecimal.ZERO)
                        .subtract(view.fixedByCategory().getOrDefault(id, BigDecimal.ZERO));
                BigDecimal budget = id == null ? null
                        : input.plans().getOrDefault(m.month(), PlanMonth.EMPTY).budgetByCategory().get(id);
                if (budget != null && budget.signum() > 0) {
                    withBudget++;
                    budgetSum = budgetSum.add(budget);
                    if (variablePart.compareTo(budget) <= 0) {
                        budgetMonths++;
                    }
                } else {
                    budget = null;
                }
                perMonth.add(new CategoryMonth(m.month().toString(), money(amount), money(variablePart),
                        budget == null ? null : money(budget)));
            }
            BigDecimal average = divide(total, n);
            BigDecimal previousAverage = previousMonths == null ? null
                    : divide(sum(previousMonths, m -> m.expenseByCategory().getOrDefault(id, BigDecimal.ZERO)),
                            previousMonths.size());
            lines.add(new CategoryLine(id, names.name(id), names.icon(id), money(total), average, withAmount,
                    divide(fixedTotal, n), divide(total.subtract(fixedTotal), n),
                    previousAverage == null ? null : change(average, previousAverage),
                    withBudget == 0 ? null : budgetMonths, withBudget == 0 ? null : withBudget,
                    withBudget == 0 ? null : divide(budgetSum, withBudget), perMonth));
        }
        lines.sort(ORDER);
        return lines;
    }

    private static List<CategoryLine> incomeLines(List<MonthData> months, List<MonthData> previousMonths, Names names) {
        int n = months.size();
        Set<Long> ids = new LinkedHashSet<>();
        months.forEach(m -> ids.addAll(m.incomeByCategory().keySet()));
        List<CategoryLine> lines = new ArrayList<>();
        for (Long id : ids) {
            BigDecimal total = sum(months, m -> m.incomeByCategory().getOrDefault(id, BigDecimal.ZERO));
            int withAmount = (int) months.stream().filter(m -> m.incomeByCategory().containsKey(id)).count();
            BigDecimal average = divide(total, n);
            BigDecimal previousAverage = previousMonths == null ? null
                    : divide(sum(previousMonths, m -> m.incomeByCategory().getOrDefault(id, BigDecimal.ZERO)),
                            previousMonths.size());
            List<CategoryMonth> perMonth = months.stream()
                    .map(m -> new CategoryMonth(m.month().toString(),
                            money(m.incomeByCategory().getOrDefault(id, BigDecimal.ZERO)), null, null))
                    .toList();
            lines.add(new CategoryLine(id, names.name(id), names.icon(id), money(total), average, withAmount, null,
                    null, previousAverage == null ? null : change(average, previousAverage), null, null, null,
                    perMonth));
        }
        lines.sort(ORDER);
        return lines;
    }

    /** R34: the largest sum first, then by name and id. */
    private static final Comparator<CategoryLine> ORDER = Comparator.comparing(CategoryLine::total).reversed()
            .thenComparing(CategoryLine::name)
            .thenComparing(CategoryLine::id, Comparator.nullsLast(Comparator.naturalOrder()));

    // R43: income per category, fixed per category, variable by stage (2: none, 3: counterparties, 4: categories)
    private static Flows flows(
            int stage, List<CategoryLine> income, List<CategoryLine> expenses, Averages averages,
            List<SpendingCalculator.Expense> variableExpenses, List<MonthData> months) {
        int n = months.size();
        Function<CategoryLine, BigDecimal> fixedTotal =
                line -> sum(months, m -> m.fixedByCategory().getOrDefault(line.id(), BigDecimal.ZERO));
        List<Flow> incomeFlows = income.stream().map(line -> new Flow(line.name(), line.average(), line.total()))
                .sorted(Comparator.comparing(Flow::average).reversed()).toList();
        List<Flow> fixedFlows = expenses.stream().filter(line -> line.averageFixed().signum() > 0)
                .map(line -> new Flow(line.name(), line.averageFixed(), money(fixedTotal.apply(line))))
                .sorted(Comparator.comparing(Flow::average).reversed()).toList();
        List<Flow> variableFlows = new ArrayList<>();
        if (stage == 3) {
            List<SpendingCalculator.Counterparty> top = SpendingCalculator.counterparties(variableExpenses, n).stream()
                    .limit(SANKEY_COUNTERPARTIES).toList();
            BigDecimal shown = BigDecimal.ZERO;
            BigDecimal shownTotal = BigDecimal.ZERO;
            for (SpendingCalculator.Counterparty c : top) {
                variableFlows.add(new Flow(c.name(), c.averagePerMonth(), money(c.total())));
                shown = shown.add(c.averagePerMonth());
                shownTotal = shownTotal.add(c.total());
            }
            BigDecimal rest = averages.variable().subtract(shown);
            BigDecimal restTotal = sum(months, MonthData::variable).subtract(shownTotal).max(BigDecimal.ZERO);
            if (rest.signum() > 0) {
                variableFlows.add(new Flow(MORE_COUNTERPARTIES, money(rest), money(restTotal)));
            }
        } else if (stage == 4) {
            expenses.stream().filter(line -> line.averageVariable().signum() > 0)
                    .map(line -> new Flow(line.name(), line.averageVariable(),
                            money(line.total().subtract(fixedTotal.apply(line)))))
                    .sorted(Comparator.comparing(Flow::average).reversed())
                    .forEach(variableFlows::add);
        }
        return new Flows(incomeFlows, fixedFlows, variableFlows);
    }

    // R44: the cards in a fixed order; a card without data is left out
    private static List<Insight> insights(
            Input input, List<MonthData> months, Averages averages, PlanVsActual plan, List<CategoryLine> expenses,
            Comparison previous, List<SpendingCalculator.Expense> variableExpenses) {
        int n = months.size();
        int stage = input.stage();
        List<Insight> cards = new ArrayList<>();
        if (averages.income().signum() > 0) {
            cards.add(card("SAVING_RATE", null, averages.saving(), money(sum(months, MonthData::saving)),
                    averages.savingRate(), (int) months.stream().filter(m -> m.saving().signum() > 0).count(), n,
                    null, null, null, null));
            cards.add(card("FIXED_SHARE", null, averages.fixed(), null,
                    SpendingCalculator.share(averages.fixed(), averages.income()), null, null, null, null, null, null));
        }
        if (n >= 2) {
            MonthData most = months.get(0);
            MonthData least = months.get(0);
            for (MonthData m : months) {
                if (m.expenses().compareTo(most.expenses()) > 0) {
                    most = m;
                }
                if (m.expenses().compareTo(least.expenses()) < 0) {
                    least = m;
                }
            }
            cards.add(card("MOST_EXPENSIVE_MONTH", null, money(most.expenses()), money(least.expenses()), null, null,
                    null, most.month().toString(), least.month().toString(), null, null));
        }
        BigDecimal before = input.fixedChanges().stream().map(FixedChange::before).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal after = input.fixedChanges().stream().map(FixedChange::after).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal increase = after.subtract(before);
        if (increase.signum() > 0) {
            // E21: items of the same name as one line; the three that rose most and how many rose in all
            Map<String, BigDecimal> rise = new LinkedHashMap<>();
            input.fixedChanges().forEach(c -> rise.merge(c.name(), c.after().subtract(c.before()), BigDecimal::add));
            List<String> raised = rise.entrySet().stream().filter(e -> e.getValue().signum() > 0)
                    .sorted(Map.Entry.<String, BigDecimal>comparingByValue().reversed()
                            .thenComparing(Map.Entry.comparingByKey()))
                    .map(Map.Entry::getKey).toList();
            cards.add(card("FIXED_INCREASE", null, money(increase), money(increase.multiply(BigDecimal.valueOf(12))),
                    null, raised.size(), null, null, null, null, raised.subList(0, Math.min(3, raised.size()))));
        }
        if (stage == 2 && plan.variable().plan().signum() > 0) {
            cards.add(card("VARIABLE_VS_BUDGETS", null, plan.variable().actual(), plan.variable().plan(),
                    SpendingCalculator.share(plan.variable().actual(), plan.variable().plan()),
                    plan.variable().monthsInPlan(), n, null, null, null, null));
        }
        if (stage >= 3 && !variableExpenses.isEmpty()) {
            SpendingCalculator.Expense largest = SpendingCalculator.largest(variableExpenses).get(0);
            cards.add(card("LARGEST_EXPENSE", largest.counterparty(), money(largest.amount()), null, null, null, null,
                    null, null, largest.date().toString(),
                    stage == 4 ? List.of(Objects.requireNonNullElse(largest.categoryName(), WITHOUT_CATEGORY)) : List.of()));
            SpendingCalculator.Counterparty top = SpendingCalculator.counterparties(variableExpenses, n).get(0);
            cards.add(card("TOP_COUNTERPARTY", top.name(), top.total(),
                    top.total().divide(BigDecimal.valueOf(top.count()), 2, RoundingMode.HALF_UP), null, top.count(),
                    null, null, null, null, null));
            List<SpendingCalculator.Expense> small = variableExpenses.stream()
                    .filter(e -> e.amount().compareTo(SpendingCalculator.SMALL_LIMIT) < 0).toList();
            if (!small.isEmpty()) {
                BigDecimal smallSum = small.stream().map(SpendingCalculator.Expense::amount)
                        .reduce(BigDecimal.ZERO, BigDecimal::add);
                cards.add(card("SMALL_AMOUNTS", null, money(smallSum), divide(smallSum, n), null, small.size(), null,
                        null, null, null, null));
            }
        }
        if (stage == 4) {
            if (previous != null) {
                biggestChange(months, expenses, input).ifPresent(cards::add);
            }
            expenses.stream()
                    .filter(line -> line.budgetMonths() != null && line.budgetMonths() < line.monthsWithBudget())
                    .min(Comparator.comparing(CategoryLine::budgetMonths)
                            .thenComparing(CategoryLine::average, Comparator.reverseOrder()))
                    .ifPresent(line -> cards.add(card("BUDGET_MISSED_MOST", line.name(), line.averageBudget(),
                            divide(line.months().stream().map(CategoryMonth::variable)
                                    .reduce(BigDecimal.ZERO, BigDecimal::add), n), null, line.budgetMonths(), line.monthsWithBudget(), null, null,
                            null, null)));
        }
        return cards;
    }

    // R44: the expense category with the largest change of its average against the months before
    private static java.util.Optional<Insight> biggestChange(
            List<MonthData> months, List<CategoryLine> expenses, Input input) {
        int requested = months.size();
        YearMonth previousFrom = input.from().minusMonths(
                (int) ChronoUnit.MONTHS.between(input.from(), input.to()) + 1);
        List<MonthData> previous = Stream.iterate(previousFrom, m -> m.isBefore(input.from()), m -> m.plusMonths(1))
                .map(month -> monthData(input, month)).toList();
        Names names = new Names(input.bookings());
        Set<Long> ids = new LinkedHashSet<>();
        expenses.forEach(line -> ids.add(line.id()));
        previous.forEach(m -> ids.addAll(m.expenseByCategory().keySet()));
        Insight best = null;
        BigDecimal bestChange = BigDecimal.ZERO;
        for (Long id : ids) {
            BigDecimal now = divide(sum(months, m -> m.expenseByCategory().getOrDefault(id, BigDecimal.ZERO)), requested);
            BigDecimal before = divide(sum(previous, m -> m.expenseByCategory().getOrDefault(id, BigDecimal.ZERO)),
                    previous.size());
            BigDecimal difference = now.subtract(before);
            if (difference.abs().compareTo(bestChange.abs()) > 0) {
                bestChange = difference;
                best = card("BIGGEST_CHANGE", names.name(id), difference, before, null, previous.size(), null, null,
                        null, null, null);
            }
        }
        return java.util.Optional.ofNullable(best);
    }

    private static Insight card(
            String type, String label, BigDecimal amount, BigDecimal amount2, BigDecimal share, Integer count,
            Integer count2, String month, String month2, String date, List<String> names) {
        return new Insight(type, label, amount, amount2, share, count, count2, month, month2, date,
                names == null ? List.of() : names);
    }

    /** Change of an average in whole percent (HALF_UP), null when the average before is 0 (R43). */
    static Integer change(BigDecimal now, BigDecimal before) {
        if (before == null || before.signum() == 0) {
            return null;
        }
        return now.subtract(before).multiply(HUNDRED).divide(before.abs(), 0, RoundingMode.HALF_UP).intValue();
    }

    private static BigDecimal sum(List<MonthData> months, Function<MonthData, BigDecimal> value) {
        return months.stream().map(value).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private static BigDecimal average(List<MonthData> months, Function<MonthData, BigDecimal> value, int n) {
        return divide(sum(months, value), n);
    }

    private static BigDecimal divide(BigDecimal value, int n) {
        return value.divide(BigDecimal.valueOf(n), 2, RoundingMode.HALF_UP);
    }

    private static BigDecimal money(BigDecimal value) {
        return value.setScale(2, RoundingMode.HALF_UP);
    }

    /** Name and icon of a calculation category from its latest booking; "Ohne Kategorie" without one (R37). */
    private static final class Names {
        private final Map<Long, Booking> latest = new HashMap<>();

        Names(List<Booking> bookings) {
            for (Booking b : bookings) {
                if (b.categoryId() != null) {
                    latest.merge(b.categoryId(), b, (a, c) -> c.date().isAfter(a.date()) ? c : a);
                }
            }
        }

        String name(Long id) {
            if (id == null) {
                return WITHOUT_CATEGORY;
            }
            Booking b = latest.get(id);
            return b == null || b.categoryName() == null ? WITHOUT_CATEGORY : b.categoryName();
        }

        String icon(Long id) {
            Booking b = id == null ? null : latest.get(id);
            return b == null ? null : b.icon();
        }
    }

    /**
     * E22 (R43): per account the balance from the nearest balance from the bank at the end of the month before the
     * first counted month and of every counted month, the gaps and the check. A gap lies in the section between two
     * month ends that holds the day it counts from; the check counts the balances whose day of a gap, whether there is
     * one or not, lies in the period (after the end of the month before the first counted month up to the end of the
     * last).
     */
    private static List<AccountLine> accountLines(List<AccountSpan> spans, List<YearMonth> counted) {
        List<LocalDate> days = new ArrayList<>();
        days.add(counted.get(0).minusMonths(1).atEndOfMonth());
        counted.forEach(m -> days.add(m.atEndOfMonth()));
        LocalDate first = days.get(0);
        LocalDate last = days.get(days.size() - 1);
        List<AccountLine> lines = new ArrayList<>();
        for (AccountSpan span : spans) {
            List<AccountBalance.Statement> statements = span.statements();
            Map<YearMonth, BigDecimal> gapByMonth = new HashMap<>();
            BigDecimal gapTotal = null;
            int gaps = 0;
            int checks = 0;
            for (AccountBalance.Gap gap : AccountBalance.checks(statements, span.entries())) {
                if (!gap.day().isAfter(first) || gap.day().isAfter(last)) {
                    continue;
                }
                checks++;
                if (gap.amount().signum() == 0) {
                    continue;
                }
                LocalDate start = days.stream().filter(d -> d.isBefore(gap.day())).reduce((a, b) -> b).orElseThrow();
                gapByMonth.merge(YearMonth.from(start), gap.amount(), BigDecimal::add);
                gapTotal = (gapTotal == null ? BigDecimal.ZERO : gapTotal).add(gap.amount().abs());
                gaps++;
            }
            List<AccountMonth> months = new ArrayList<>();
            for (YearMonth m : counted) {
                BigDecimal balance = AccountBalance.fromNearest(statements, span.entries(), m.atEndOfMonth());
                boolean entered = statements.stream().anyMatch(x -> YearMonth.from(x.date()).equals(m));
                BigDecimal gap = gapByMonth.get(m);
                months.add(new AccountMonth(m.toString(), balance == null ? null : money(balance), entered,
                        gap == null ? null : money(gap)));
            }
            BigDecimal startBalance = AccountBalance.fromNearest(statements, span.entries(), first);
            BigDecimal endBalance = AccountBalance.fromNearest(statements, span.entries(), last);
            lines.add(new AccountLine(span.id(), span.name(), startBalance == null ? null : money(startBalance),
                    endBalance == null ? null : money(endBalance),
                    startBalance == null ? null : money(endBalance.subtract(startBalance)), statements.size(), checks,
                    gaps, gapTotal == null ? null : money(gapTotal),
                    statements.stream().anyMatch(s -> s.holdings() == AccountBalance.Holdings.SAME_DAY), months));
        }
        return lines;
    }
}
