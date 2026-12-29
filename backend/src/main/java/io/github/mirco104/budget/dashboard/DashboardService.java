package io.github.mirco104.budget.dashboard;

import io.github.mirco104.budget.category.CategoryService;
import io.github.mirco104.budget.dashboard.DashboardCalculator.CategoryData;
import io.github.mirco104.budget.plan.TermService;
import io.github.mirco104.budget.closing.ClosedMonthRepository;
import io.github.mirco104.budget.closing.MonthClosing;
import io.github.mirco104.budget.goal.SavingGoal;
import io.github.mirco104.budget.plan.PlannedItem;
import io.github.mirco104.budget.pot.PotLedger;
import io.github.mirco104.budget.pot.PotService;
import io.github.mirco104.budget.transaction.SavingService;
import io.github.mirco104.budget.transaction.Transaction;
import java.util.ArrayList;
import io.github.mirco104.budget.plan.PlanCalculator;
import io.github.mirco104.budget.plan.PlanService;
import io.github.mirco104.budget.dashboard.DashboardCalculator.TransactionData;
import io.github.mirco104.budget.transaction.TransactionRepository;
import io.github.mirco104.budget.user.CurrentUser;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.HashMap;
import java.util.List;
import java.util.Set;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class DashboardService {

    private final CategoryService categoryService;
    private final TransactionRepository transactionRepository;
    private final PotService potService;
    private final ClosedMonthRepository closedMonthRepository;
    private final SavingService savingService;
    private final PlanService planService;
    private final TermService termService;
    private final CurrentUser currentUser;
    private final Clock clock;
    private final DashboardCalculator calculator = new DashboardCalculator();

    public DashboardService(
            CategoryService categoryService, TransactionRepository transactionRepository, PlanService planService,
            TermService termService, CurrentUser currentUser, Clock clock,
            SavingService savingService, PotService potService, ClosedMonthRepository closedMonthRepository) {
        this.potService = potService;
        this.closedMonthRepository = closedMonthRepository;
        this.savingService = savingService;
        this.categoryService = categoryService;
        this.transactionRepository = transactionRepository;
        this.planService = planService;
        this.termService = termService;
        this.currentUser = currentUser;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public DashboardResponse calculate(YearMonth month) {
        YearMonth currentMonth = YearMonth.now(clock);
        Averages averages = averages(month, currentMonth);
        DashboardResponse real = calculate(month, averages.income(), averages.expenses(), currentMonth);
        PotLedger ledger = potService.load(month.atEndOfMonth(), null);
        return withReserves(month, real, averages, currentMonth, ledger).withCards(savingCard(month, ledger),
                expectedCard(month), month.equals(currentMonth) ? openLeftover(currentMonth, ledger) : null);
    }

    /** P10, R92: what is left of the month. */
    @Transactional(readOnly = true)
    public BigDecimal leftover(YearMonth month) {
        return leftover(month, potService.load(month.atEndOfMonth(), null));
    }

    private BigDecimal leftover(YearMonth month, PotLedger ledger) {
        DashboardResponse actuals = actuals(month);
        BigDecimal saving = savingService.savedBetween(currentUser.get(), month.atDay(1), month.atEndOfMonth()).stream()
                .map(SavingService.Saved::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
        return MonthClosing.leftover(actuals.incomeTotal(), actuals.expenses().actual(), saving,
                ledger.setAsideFor(month), ledger.paidIn(month));
    }

    // R93: as the bell asks (decision 65)
    private DashboardResponse.OpenLeftover openLeftover(YearMonth currentMonth, PotLedger ledger) {
        YearMonth month = MonthClosing.monthToAsk(currentMonth);
        boolean closed = closedMonthRepository.findByOwnerAndMonth(currentUser.get(), month.atDay(1)).isPresent();
        BigDecimal leftover = leftover(month, ledger);
        return MonthClosing.asks(leftover, closed, month, firstEntryMonth())
                ? new DashboardResponse.OpenLeftover(month.toString(), leftover) : null;
    }

    /**
     * R89, R90: the budget lines count what the month sets aside for a reserve instead of what the reserve pays; what a
     * reserve or a saving goal lacks for an expense counts in the budget.
     */
    private DashboardResponse withReserves(YearMonth month, DashboardResponse real, Averages averages,
            YearMonth currentMonth, PotLedger ledger) {
        List<Transaction> bookings = transactionRepository
                .findCountedBetween(currentUser.get(), month.atDay(1), month.atEndOfMonth());
        Set<Long> fix = bookings.isEmpty() ? Set.of() : termService.fixIds(month.atDay(1), month.atEndOfMonth());
        List<TransactionData> entries = new ArrayList<>();
        Map<UUID, BigDecimal> paid = new HashMap<>();
        Map<UUID, BigDecimal> covered = new HashMap<>();
        BigDecimal variableFromPots = BigDecimal.ZERO;
        for (Transaction t : bookings) {
            PotLedger.Payment payment = ledger.payment(t);
            BigDecimal fromPot = payment == null ? BigDecimal.ZERO : payment.amount();
            if (payment != null && payment.pot().reserve() != null) {
                UUID key = payment.pot().reserve().itemKey();
                paid.merge(key, t.getAmount().negate(), BigDecimal::add);
                covered.merge(key, fromPot, BigDecimal::add);
            }
            if (!fix.contains(t.getId())) {
                variableFromPots = variableFromPots.add(fromPot);
            }
            BigDecimal rest = t.getAmount().add(fromPot);
            if (rest.signum() != 0) {
                entries.add(new TransactionData(calculationId(t), rest, t.getDate(), fix.contains(t.getId())));
            }
        }
        List<DashboardResponse.ReserveMonth> reserves = new ArrayList<>();
        for (PotLedger.Pot pot : ledger.reservesIn(month)) {
            PlannedItem item = pot.reserve().at(month);
            BigDecimal monthly = pot.result().setAsideIn(month);
            BigDecimal paidInMonth = paid.getOrDefault(item.getItemKey(), BigDecimal.ZERO).setScale(2);
            BigDecimal fromPot = covered.getOrDefault(item.getItemKey(), BigDecimal.ZERO).setScale(2);
            Long category = item.getCategory().getCalculationCategory().getId();
            LocalDate nextDue = item.schedule().termsBetween(month.atDay(1),
                    month.plusMonths(item.getRhythmCount()).atEndOfMonth()).stream().findFirst().orElse(null);
            reserves.add(new DashboardResponse.ReserveMonth(item.getId(), item.getName(), category,
                    item.getAmount().abs(), monthly, pot.standAt(month.atEndOfMonth()).add(fromPot),
                    nextDue != null && YearMonth.from(nextDue).equals(month), nextDue, paidInMonth, fromPot,
                    paidInMonth.subtract(fromPot), item.getRhythmCount()));
            if (monthly.signum() > 0) {
                entries.add(new TransactionData(category, monthly.negate(), month.atDay(1), true));
            }
        }
        DashboardResponse budget = calculator.calculate(
                categoriesOf(month), entries, month, averages.income(), averages.expenses(), currentMonth);
        return real.withBudget(budget.categories(), budget.expenses(), reserves, ledger.paidIn(month),
                variableFromPots);
    }

    // P9, R92: the planned saving and what was saved, per saving goal, savings plan and without both
    private DashboardResponse.SavingCard savingCard(YearMonth month, PotLedger ledger) {
        PlanCalculator.Result plan = planService.calculate(month);
        Map<Long, String> planOf = new HashMap<>();
        ledger.terms().stream().filter(e -> e.item().isSaving() && e.transactionId() != null)
                .forEach(e -> planOf.put(e.transactionId(), e.item().getName()));
        Map<String, BigDecimal> lines = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        BigDecimal withoutGoal = BigDecimal.ZERO;
        BigDecimal actual = BigDecimal.ZERO;
        for (SavingService.Saved saved
                : savingService.savedBetween(currentUser.get(), month.atDay(1), month.atEndOfMonth())) {
            actual = actual.add(saved.amount());
            String name = nameOf(saved, ledger, planOf);
            if (name == null) {
                withoutGoal = withoutGoal.add(saved.amount());
            } else {
                lines.merge(name, saved.amount(), BigDecimal::add);
            }
        }
        List<DashboardResponse.SavingLine> result = new ArrayList<>();
        lines.forEach((name, amount) -> result.add(new DashboardResponse.SavingLine(name, amount)));
        result.add(new DashboardResponse.SavingLine("Ohne Ziel", withoutGoal));
        result.removeIf(line -> line.amount().signum() == 0);
        return new DashboardResponse.SavingCard(plan.saving(), plan.savingRate(),
                actual.setScale(2, java.math.RoundingMode.HALF_UP), result, ledger.setAsideFor(month));
    }

    private static String nameOf(SavingService.Saved saved, PotLedger ledger, Map<Long, String> planOf) {
        SavingGoal goal = saved.carrier() == null || ledger.goalOf(saved.carrier()) == null ? saved.goal()
                : ledger.goalOf(saved.carrier());
        if (goal != null || saved.carrier() == null) {
            return goal == null ? null : goal.getName();
        }
        Transaction t = saved.carrier();
        for (Transaction side : new Transaction[] {t, t.getTransferPeer(), t.getTransferCounterpart()}) {
            if (side != null && planOf.containsKey(side.getId())) {
                return planOf.get(side.getId());
            }
        }
        return null;
    }

    // P5: the terms of the month whose money is not booked yet (decision 132: also a savings plan bought before its transfer)
    private DashboardResponse.ExpectedCard expectedCard(YearMonth month) {
        List<TermService.Evaluated> open = termService.terms(month.atDay(1), month.atEndOfMonth()).stream()
                .filter(TermService.Evaluated::open)
                .toList();
        BigDecimal total = open.stream().map(e -> e.item().getAmount()).reduce(BigDecimal.ZERO, BigDecimal::add);
        return new DashboardResponse.ExpectedCard(open.size(), total.setScale(2, java.math.RoundingMode.HALF_UP));
    }

    /** Ē(M) and Emin(M) (R23), for orientation on the planning page (P4). */
    @Transactional(readOnly = true)
    public IncomeAverage.Result incomeAverage(YearMonth month) {
        return averages(month, YearMonth.now(clock)).income();
    }

    /**
     * Income, expenses and actuals of a month without Ē(M) and Ā(M) (R23), for the analysis (R14): the averages
     * would cost twelve more months per month.
     */
    @Transactional(readOnly = true)
    public DashboardResponse actuals(YearMonth month) {
        return calculate(month, IncomeAverage.Result.EMPTY, null, YearMonth.now(clock));
    }

    /** Month of the earliest booking, null without any (R14, R23); planned items are no actuals (P1). */
    @Transactional(readOnly = true)
    public YearMonth firstEntryMonth() {
        LocalDate first = transactionRepository.findMinDate(currentUser.get());
        return first == null ? null : YearMonth.from(first);
    }

    // P3: the plan of a category is the target of the dashboard line (R5, R6)
    private DashboardResponse calculate(
            YearMonth month, IncomeAverage.Result average, BigDecimal averageExpenses, YearMonth currentMonth) {
        return calculator.calculate(
                categoriesOf(month), entries(month, month), month, average, averageExpenses, currentMonth);
    }

    private List<CategoryData> categoriesOf(YearMonth month) {
        Map<Long, BigDecimal> plan = planService.calculate(month).planByCategory();
        // R32: a subcategory counts in its parent, so only top-level categories are lines
        return categoryService.findCalculationCategories().stream()
                .map(category -> new CategoryData(category.getId(), category.getName(), plan.get(category.getId())))
                .toList();
    }

    private record Averages(IncomeAverage.Result income, BigDecimal expenses) {
    }

    // R23: E and A of every month that counts, from one query
    private Averages averages(YearMonth month, YearMonth currentMonth) {
        YearMonth firstEntryMonth = firstEntryMonth();
        IncomeAverage.Result window = IncomeAverage.window(firstEntryMonth, month, currentMonth);
        if (window.months() == 0) {
            return new Averages(IncomeAverage.Result.EMPTY, null);
        }
        List<TransactionData> entries = entries(window.from(), window.to());
        Map<YearMonth, BigDecimal> income = new HashMap<>();
        Map<YearMonth, BigDecimal> expenses = new HashMap<>();
        for (YearMonth m = window.from(); !m.isAfter(window.to()); m = m.plusMonths(1)) {
            income.put(m, DashboardCalculator.incomeOf(entries, m));
            expenses.put(m, DashboardCalculator.expensesOf(entries, m));
        }
        return new Averages(
                IncomeAverage.of(income, firstEntryMonth, month, currentMonth),
                IncomeAverage.of(expenses, firstEntryMonth, month, currentMonth).average());
    }

    // P1: only real bookings count; R27: no transfers. A booking that fulfils a term is fix (P5); the flag
    // "recurring" of the calculator carries it
    private List<TransactionData> entries(YearMonth from, YearMonth to) {
        List<Transaction> bookings = transactionRepository
                .findCountedBetween(currentUser.get(), from.atDay(1), to.atEndOfMonth());
        Set<Long> fix = bookings.isEmpty() ? Set.of() : termService.fixIds(from.atDay(1), to.atEndOfMonth());
        return bookings.stream()
                .map(transaction -> new TransactionData(
                        calculationId(transaction), transaction.getAmount(),
                        transaction.getDate(),
                        fix.contains(transaction.getId())))
                .toList();
    }

    // R32, R37: the calculation category of a booking, null for one without a category
    private static Long calculationId(Transaction t) {
        return t.getCategory() == null ? null : t.getCategory().getCalculationCategory().getId();
    }
}
