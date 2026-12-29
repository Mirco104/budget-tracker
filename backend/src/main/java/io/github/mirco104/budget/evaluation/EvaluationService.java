package io.github.mirco104.budget.evaluation;

import io.github.mirco104.budget.bankaccount.AccountOverviewService;
import io.github.mirco104.budget.category.Category;
import io.github.mirco104.budget.category.CategoryRepository;
import io.github.mirco104.budget.common.InvalidFieldException;
import io.github.mirco104.budget.common.NotFoundException;
import io.github.mirco104.budget.dashboard.DashboardService;
import io.github.mirco104.budget.evaluation.EvaluationCalculator.AccountSpan;
import io.github.mirco104.budget.evaluation.EvaluationCalculator.Booking;
import io.github.mirco104.budget.evaluation.EvaluationCalculator.FixedChange;
import io.github.mirco104.budget.evaluation.EvaluationCalculator.PlanMonth;
import io.github.mirco104.budget.evaluation.EvaluationCalculator.Saved;
import io.github.mirco104.budget.plan.PlanCalculator;
import io.github.mirco104.budget.plan.PlanCalculator.Group;
import io.github.mirco104.budget.plan.PlanService;
import io.github.mirco104.budget.plan.PlannedItem;
import io.github.mirco104.budget.plan.TermService;
import io.github.mirco104.budget.pot.PotLedger;
import io.github.mirco104.budget.pot.PotService;
import io.github.mirco104.budget.transaction.Transaction;
import io.github.mirco104.budget.transaction.TransactionRepository;
import io.github.mirco104.budget.user.CurrentUser;
import io.github.mirco104.budget.user.User;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** The Auswertung per stage (R41 to R46, spec section 26) of the signed-in user (R15). */
@Service
public class EvaluationService {

    static final int MAX_PERIOD = 120;
    static final int NEWEST_BOOKINGS = 8;
    static final String WITHOUT_COUNTERPARTY = "Ohne Gegenseite";

    private final TransactionRepository transactionRepository;
    private final io.github.mirco104.budget.transaction.SavingService savingService;
    private final PotService potService;
    private final CategoryRepository categoryRepository;
    private final TermService termService;
    private final PlanService planService;
    private final DashboardService dashboardService;
    private final AccountOverviewService accountOverviewService;
    private final CurrentUser currentUser;
    private final Clock clock;

    public EvaluationService(
            TransactionRepository transactionRepository, CategoryRepository categoryRepository,
            TermService termService, PlanService planService, DashboardService dashboardService,
            AccountOverviewService accountOverviewService, CurrentUser currentUser, Clock clock,
            io.github.mirco104.budget.transaction.SavingService savingService, PotService potService) {
        this.potService = potService;
        this.savingService = savingService;
        this.transactionRepository = transactionRepository;
        this.categoryRepository = categoryRepository;
        this.termService = termService;
        this.planService = planService;
        this.dashboardService = dashboardService;
        this.accountOverviewService = accountOverviewService;
        this.currentUser = currentUser;
        this.clock = clock;
    }

    /** The chosen period V to B, checked like the look back (R14). */
    record Period(YearMonth from, YearMonth to) {

        int length() {
            return (int) ChronoUnit.MONTHS.between(from, to) + 1;
        }
    }

    /**
     * Both null means the 12 months before H; V ≤ B ≤ H and at most 120 months, otherwise 400 (R14, R43). Ticket #244:
     * B may be the current month, whose numbers are not final yet.
     */
    Period period(YearMonth from, YearMonth to) {
        YearMonth current = YearMonth.now(clock);
        YearMonth last = to == null ? current.minusMonths(1) : to;
        YearMonth first = from == null ? current.minusMonths(12) : from;
        if (first.isAfter(last)) {
            throw new InvalidFieldException("to", "„Bis“ darf nicht vor „Von“ liegen.");
        }
        if (last.isAfter(current)) {
            throw new InvalidFieldException("to", "„Bis“ darf nicht nach dem aktuellen Monat liegen.");
        }
        if (ChronoUnit.MONTHS.between(first, last) + 1 > MAX_PERIOD) {
            throw new InvalidFieldException("from", "Der Zeitraum darf höchstens " + MAX_PERIOD + " Monate lang sein.");
        }
        return new Period(first, last);
    }

    /** Rückblick and Kategorien (R43, R44, R46). */
    @Transactional(readOnly = true)
    public EvaluationResponse evaluation(YearMonth from, YearMonth to) {
        Period period = period(from, to);
        User user = currentUser.get();
        int stage = user.getIstStage();
        YearMonth firstEntry = dashboardService.firstEntryMonth();
        List<YearMonth> counted = EvaluationCalculator.countedMonths(period.from(), period.to(), firstEntry);
        if (counted.isEmpty()) {
            return EvaluationCalculator.calculate(new EvaluationCalculator.Input(stage, period.from(), period.to(),
                    firstEntry, List.of(), List.of(), List.of(), Map.of(), Map.of(), Map.of(), List.of(), List.of()));
        }
        // One query from the start of the months before the period (the comparison, R43) to its end
        YearMonth queryFrom = period.from().minusMonths(period.length());
        LocalDate start = queryFrom.atDay(1);
        LocalDate end = period.to().atEndOfMonth();
        List<Transaction> transactions = transactionRepository.findCountedBetween(user, start, end);
        Set<Long> fix = transactions.isEmpty() ? Set.of() : termService.fixIds(start, end);
        List<Booking> bookings = transactions.stream().map(t -> booking(t, t.getAmount(), fix)).toList();
        // R92: Gespart, netto with sign, with the saving goals and without the reserves
        List<Saved> savings = savingService.savedBetween(user, start, end).stream()
                .map(s -> new Saved(s.date(), s.amount()))
                .toList();

        // R92: what reserves got minus what reserves and saving goals paid
        PotLedger ledger = potService.load(end, null);
        Map<YearMonth, BigDecimal> setAside = new HashMap<>();
        for (YearMonth m = queryFrom; !m.isAfter(period.to()); m = m.plusMonths(1)) {
            setAside.put(m, ledger.setAsideFor(m).subtract(ledger.paidIn(m)));
        }

        // R90, decision 191: as on the Übersicht the rest of each booking and the shares of the reserves
        List<Booking> budgetBookings = new ArrayList<>(transactions.stream()
                .map(t -> booking(t, ledger.fromBudget(t), fix)).filter(b -> b.amount().signum() != 0).toList());
        for (YearMonth m : counted) {
            for (PotLedger.Pot pot : ledger.reservesIn(m)) {
                Category category = pot.reserve().at(m).getCategory().getCalculationCategory();
                budgetBookings.add(new Booking(m.atDay(1), pot.result().setAsideIn(m).negate(), category.getId(),
                        category.getName(), category.getIcon(), true, pot.name()));
            }
        }

        // R36 (stage 2 only): 0 without a balance or when more was spent than expected
        Map<YearMonth, BigDecimal> fromBalance = new HashMap<>();
        if (stage == 2) {
            for (YearMonth m = queryFrom; !m.isAfter(period.to()); m = m.plusMonths(1)) {
                if (firstEntry.isAfter(m)) {
                    continue;
                }
                AccountOverviewService.VariableResponse variable = accountOverviewService.variable(m);
                if (variable.amount() != null && !variable.moreThanExpected()) {
                    fromBalance.put(m, variable.amount());
                }
            }
        }

        List<PlannedItem> items = planService.findAll();
        List<PlanCalculator.ItemData> data = items.stream().map(PlannedItem::data).toList();
        Map<YearMonth, PlanMonth> plans = new LinkedHashMap<>();
        for (YearMonth m : counted) {
            PlanCalculator.Result plan = PlanCalculator.of(data, m);
            plans.put(m, new PlanMonth(plan.income(), plan.fixed(), plan.budgets(), plan.saving(),
                    PlanCalculator.categoryTotals(data, m, Group.BUDGET)));
        }

        // E22 (R43): the accounts with their balances from the bank and bookings; the calculator counts from them
        List<AccountSpan> accounts = accountOverviewService.histories().stream()
                .map(a -> new AccountSpan(a.id(), a.name(), a.statements(), a.entries()))
                .toList();

        return EvaluationCalculator.calculate(new EvaluationCalculator.Input(stage, period.from(), period.to(),
                firstEntry, bookings, budgetBookings, savings, setAside, fromBalance, plans, accounts,
                fixedChanges(items, counted.get(0), counted.get(counted.size() - 1))));
    }

    /** Ausgaben (R45); compare is a counted month of the period, without one the current month until today. */
    @Transactional(readOnly = true)
    public SpendingCalculator.Result spending(YearMonth from, YearMonth to, YearMonth compare) {
        Period period = period(from, to);
        User user = currentUser.get();
        List<YearMonth> counted = EvaluationCalculator.countedMonths(period.from(), period.to(),
                dashboardService.firstEntryMonth());
        YearMonth current = YearMonth.now(clock);
        YearMonth compareMonth = compare == null ? current : compare;
        if (!compareMonth.equals(current) && !counted.contains(compareMonth)) {
            throw new InvalidFieldException("compare", "Der Vergleichsmonat muss im Zeitraum liegen.");
        }
        List<SpendingCalculator.Expense> expenses = counted.isEmpty() ? List.of()
                : expenses(user, counted.get(0).atDay(1), period.to().atEndOfMonth(), Transaction::getAmount);
        LocalDate compareEnd = compareMonth.equals(current) ? LocalDate.now(clock) : compareMonth.atEndOfMonth();
        PotLedger ledger = potService.load(period.to().atEndOfMonth(), null);
        List<SpendingCalculator.Expense> fromBudget = counted.isEmpty() ? List.of()
                : expenses(user, counted.get(0).atDay(1), period.to().atEndOfMonth(), ledger::fromBudget);
        List<SpendingCalculator.Expense> compareExpenses = expenses(user, compareMonth.atDay(1), compareEnd,
                ledger::fromBudget);
        BigDecimal budgets = PlanCalculator.of(planService.findAll().stream().map(PlannedItem::data).toList(),
                compareMonth).budgets();
        return SpendingCalculator.of(expenses, fromBudget, counted, compareMonth, compareExpenses, LocalDate.now(clock), budgets);
    }

    /** One booking of a category in the expanded row (R46). */
    public record BookingLine(
            long id, LocalDate date, String description, String counterparty, BigDecimal amount, boolean fix) {
    }

    /** The newest bookings of a calculation category in the period and the number of all of them (R46). */
    public record BookingsResponse(int count, List<BookingLine> bookings) {
    }

    /**
     * R46: the bookings of the calculation category (null for those without a category) in the counted months, expenses
     * or income; another user's category is 404 (R15).
     */
    @Transactional(readOnly = true)
    public BookingsResponse bookings(YearMonth from, YearMonth to, Long categoryId, boolean income) {
        Period period = period(from, to);
        User user = currentUser.get();
        if (categoryId != null) {
            categoryRepository.findByIdAndOwner(categoryId, user)
                    .orElseThrow(() -> new NotFoundException("Kategorie " + categoryId + " wurde nicht gefunden."));
        }
        List<YearMonth> counted = EvaluationCalculator.countedMonths(period.from(), period.to(),
                dashboardService.firstEntryMonth());
        if (counted.isEmpty()) {
            return new BookingsResponse(0, List.of());
        }
        LocalDate start = counted.get(0).atDay(1);
        LocalDate end = period.to().atEndOfMonth();
        List<Transaction> found = transactionRepository.findCountedBetween(user, start, end).stream()
                .filter(t -> java.util.Objects.equals(calculationId(t), categoryId))
                .filter(t -> income ? t.getAmount().signum() > 0 : t.getAmount().signum() < 0)
                .sorted(Comparator.comparing(Transaction::getDate).reversed()
                        .thenComparing(Transaction::getId, Comparator.reverseOrder()))
                .toList();
        Set<Long> fix = found.isEmpty() ? Set.of() : termService.fixIds(start, end);
        return new BookingsResponse(found.size(), found.stream().limit(NEWEST_BOOKINGS)
                .map(t -> new BookingLine(t.getId(), t.getDate(), t.getDescription(), t.getCounterparty(),
                        t.getAmount(), fix.contains(t.getId())))
                .toList());
    }

    /** The plan per year and the next 12 months from the current month (R42). */
    @Transactional(readOnly = true)
    public PlanYearResponse plan() {
        List<PlanYear.Item> items = planService.findAll().stream()
                .map(item -> {
                    Category category = item.getCategory() == null ? null
                            : item.getCategory().getCalculationCategory();
                    return new PlanYear.Item(item.getId(), item.getName(),
                            category == null ? null : category.getId(), category == null ? null : category.getName(),
                            category == null ? null : category.getIcon(), item.getAmount(), item.isSaving(),
                            item.getRhythmUnit(), item.getRhythmCount(), item.getValidFrom(), item.getValidTo(),
                            item.schedule());
                })
                .toList();
        return PlanYear.of(items, YearMonth.now(clock));
    }

    // P1, P5, R32, R45: a counted booking with its calculation category, fix flag and counterparty
    private static Booking booking(Transaction t, BigDecimal amount, Set<Long> fix) {
        Category category = t.getCategory() == null ? null : t.getCategory().getCalculationCategory();
        return new Booking(t.getDate(), amount, category == null ? null : category.getId(),
                category == null ? null : category.getName(), category == null ? null : category.getIcon(),
                fix.contains(t.getId()), counterparty(t));
    }

    // R45: the variable expenses between the days: negative, no transfer, no saving, fulfilling no term; amountOf with sign
    private List<SpendingCalculator.Expense> expenses(User user, LocalDate start, LocalDate end,
            Function<Transaction, BigDecimal> amountOf) {
        List<Transaction> transactions = transactionRepository.findCountedBetween(user, start, end);
        Set<Long> fix = transactions.isEmpty() ? Set.of() : termService.fixIds(start, end);
        return transactions.stream()
                .filter(t -> t.getAmount().signum() < 0 && !fix.contains(t.getId()))
                .filter(t -> amountOf.apply(t).signum() < 0)
                .map(t -> new SpendingCalculator.Expense(t.getId(), t.getDate(), amountOf.apply(t).negate(),
                        counterparty(t),
                        t.getCategory() == null ? null : t.getCategory().getCalculationCategory().getName()))
                .toList();
    }

    // R44: the monthly share of every fixed item in the plan of the first and of the last counted month
    private static List<FixedChange> fixedChanges(List<PlannedItem> items, YearMonth first, YearMonth last) {
        Map<UUID, String> names = new LinkedHashMap<>();
        Map<UUID, BigDecimal> before = new HashMap<>();
        Map<UUID, BigDecimal> after = new HashMap<>();
        for (PlannedItem item : items) {
            PlanCalculator.ItemData data = item.data();
            if (PlanCalculator.groupOf(data) != Group.FIXED) {
                continue;
            }
            BigDecimal share = PlanCalculator.monthlyShare(item.getAmount(), item.getRhythmUnit(),
                    item.getRhythmCount());
            if (PlanCalculator.validIn(data, first)) {
                before.put(item.getItemKey(), share);
                names.putIfAbsent(item.getItemKey(), item.getName());
            }
            if (PlanCalculator.validIn(data, last)) {
                after.put(item.getItemKey(), share);
                names.put(item.getItemKey(), item.getName());
            }
        }
        return names.entrySet().stream()
                .map(e -> new FixedChange(e.getValue(), before.getOrDefault(e.getKey(), BigDecimal.ZERO),
                        after.getOrDefault(e.getKey(), BigDecimal.ZERO)))
                .toList();
    }

    // R45: the counterparty of the booking, else its description, else "Ohne Gegenseite"
    private static String counterparty(Transaction t) {
        if (t.getCounterparty() != null && !t.getCounterparty().isBlank()) {
            return t.getCounterparty().trim();
        }
        if (t.getDescription() != null && !t.getDescription().isBlank()) {
            return t.getDescription().trim();
        }
        return WITHOUT_COUNTERPARTY;
    }

    private static Long calculationId(Transaction t) {
        return t.getCategory() == null ? null : t.getCategory().getCalculationCategory().getId();
    }
}
