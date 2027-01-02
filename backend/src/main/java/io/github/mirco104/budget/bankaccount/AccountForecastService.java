package io.github.mirco104.budget.bankaccount;

import io.github.mirco104.budget.bankaccount.AccountForecast.Budget;
import io.github.mirco104.budget.bankaccount.AccountForecast.Flow;
import io.github.mirco104.budget.bankaccount.AccountForecast.Goal;
import io.github.mirco104.budget.bankaccount.AccountForecast.Result;
import io.github.mirco104.budget.bankaccount.AccountForecast.Shortage;
import io.github.mirco104.budget.bankaccount.AccountForecastResponse.AccountLine;
import io.github.mirco104.budget.bankaccount.AccountForecastResponse.BudgetLine;
import io.github.mirco104.budget.bankaccount.AccountForecastResponse.Budgets;
import io.github.mirco104.budget.bankaccount.AccountForecastResponse.ForecastLine;
import io.github.mirco104.budget.bankaccount.AccountForecastResponse.GoalLine;
import io.github.mirco104.budget.bankaccount.AccountForecastResponse.ReserveLine;
import io.github.mirco104.budget.bankaccount.AccountForecastResponse.Reserves;
import io.github.mirco104.budget.bankaccount.AccountForecastResponse.ShortageLine;
import io.github.mirco104.budget.bankaccount.AccountForecastResponse.TermGroup;
import io.github.mirco104.budget.bankaccount.AccountForecastResponse.TermLine;
import io.github.mirco104.budget.bankaccount.AccountForecastResponse.Total;
import io.github.mirco104.budget.category.Category;
import io.github.mirco104.budget.goal.SavingGoal;
import io.github.mirco104.budget.goal.SavingGoalNeed;
import io.github.mirco104.budget.plan.EntryMode;
import io.github.mirco104.budget.plan.PlanCalculator;
import io.github.mirco104.budget.plan.PlanCalculator.Group;
import io.github.mirco104.budget.plan.PlannedItem;
import io.github.mirco104.budget.plan.PlannedItemRepository;
import io.github.mirco104.budget.plan.TermSchedule;
import io.github.mirco104.budget.plan.TermService;
import io.github.mirco104.budget.pot.PotLedger;
import io.github.mirco104.budget.pot.PotLedger.Pot;
import io.github.mirco104.budget.pot.PotLedger.PotKind;
import io.github.mirco104.budget.pot.PotService;
import io.github.mirco104.budget.transaction.Transaction;
import io.github.mirco104.budget.transaction.TransactionRepository;
import io.github.mirco104.budget.user.CurrentUser;
import jakarta.persistence.EntityManager;
import jakarta.persistence.FlushModeType;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** R100 to R103 (section 31): loads what AccountForecast needs, once per request for every account. */
@Service
public class AccountForecastService {

    /** Far enough for the next term of the longest rhythm (52 months). */
    private static final int NEXT_MONTHS = 53;

    private final BankAccountRepository accountRepository;
    private final AccountOverviewService overviewService;
    private final PotService potService;
    private final TermService termService;
    private final PlannedItemRepository itemRepository;
    private final TransactionRepository transactionRepository;
    private final EntityManager entityManager;
    private final CurrentUser currentUser;
    private final Clock clock;

    public AccountForecastService(BankAccountRepository accountRepository, AccountOverviewService overviewService,
            PotService potService, TermService termService, PlannedItemRepository itemRepository,
            TransactionRepository transactionRepository, EntityManager entityManager, CurrentUser currentUser,
            Clock clock) {
        this.entityManager = entityManager;
        this.accountRepository = accountRepository;
        this.overviewService = overviewService;
        this.potService = potService;
        this.termService = termService;
        this.itemRepository = itemRepository;
        this.transactionRepository = transactionRepository;
        this.currentUser = currentUser;
        this.clock = clock;
    }

    /** A saving goal with its stand today and at the end of the month (R99, R101); shown is that one after R102. */
    public record GoalState(SavingGoal goal, BigDecimal today, BigDecimal atMonthEnd, BigDecimal shown) {

        /** What the Sparraten and bookings of this month still bring. */
        public BigDecimal stillThisMonth() {
            return atMonthEnd.subtract(today);
        }

        /** "Heute reserviert": less than the stand when not all of it fits (R102). */
        public BigDecimal reserved() {
            return shown.subtract(stillThisMonth()).max(BigDecimal.ZERO.setScale(2)).min(today);
        }
    }

    /**
     * One account: balance null without one from the bank (R110), result null as well for a depot or an archived
     * account; shortage null without one (R103).
     */
    public record AccountState(BankAccount account, BigDecimal balance, Result result, Shortage shortage,
            List<TermLine> incoming, List<TermLine> outgoing, List<BudgetLine> budgets, List<ReserveLine> reserves,
            List<GoalState> goals) {
    }

    /** Every account of the user; outside are the goals whose money lies on none of the app, ledger all of them. */
    public record State(YearMonth month, List<AccountState> accounts, List<GoalState> outside, PotLedger ledger) {

        /** The account; null for null. */
        public AccountState account(BankAccount account) {
            return accounts.stream().filter(a -> account != null && a.account().getId().equals(account.getId()))
                    .findFirst().orElse(null);
        }

        public GoalState goal(long id) {
            return java.util.stream.Stream.concat(accounts.stream().flatMap(a -> a.goals().stream()), outside.stream())
                    .filter(g -> g.goal().getId() == id).findFirst().orElse(null);
        }

        /** R102: what a goal can hold today at most on the account, null without a limit; goalId null for a new one. */
        public BigDecimal most(BankAccount account, Long goalId) {
            AccountState state = account(account);
            if (state == null || state.result() == null) {
                return null;
            }
            BigDecimal rest = state.result().rest();
            // What a goal has already it keeps, also when a newer one does not fit
            return state.goals().stream().filter(g -> g.goal().getId().equals(goalId)).findFirst()
                    .map(own -> rest.add(own.today()).max(own.reserved()))
                    .orElse(rest).max(BigDecimal.ZERO.setScale(2));
        }
    }

    @Transactional(readOnly = true)
    public State load() {
        if (TransactionSynchronizationManager.isCurrentTransactionReadOnly()) {
            return loadNow();
        }
        // Before every query Hibernate looks for changes in all loaded bookings; after the flush there are none
        entityManager.flush();
        FlushModeType mode = entityManager.getFlushMode();
        entityManager.setFlushMode(FlushModeType.COMMIT);
        try {
            return loadNow();
        } finally {
            entityManager.setFlushMode(mode);
        }
    }

    private State loadNow() {
        LocalDate today = LocalDate.now(clock);
        YearMonth month = YearMonth.from(today);
        LocalDate end = month.atEndOfMonth();
        PotLedger ledger = potService.load(end, null);
        List<TermService.Evaluated> terms = termService.dueTerms(month.atDay(1), end);
        List<TermService.Evaluated> open = terms.stream().filter(TermService.Evaluated::open).toList();
        Map<Long, TermService.Evaluated> fulfilled = terms.stream().filter(e -> e.transactionId() != null)
                .collect(Collectors.toMap(TermService.Evaluated::transactionId, e -> e));
        Map<Long, BigDecimal> balances = new HashMap<>();
        overviewService.groups().stream().flatMap(g -> g.accounts().stream())
                .filter(line -> !line.balanceMissing())
                .forEach(line -> balances.put(line.id(), line.balance()));
        // Booked for a later day of the month: not in the balance of today, and nothing to tick off
        List<Transaction> later = transactionRepository.findByOwnerAndDateBetweenOrderByDateDescIdDesc(
                currentUser.get(), today.plusDays(1), end);
        Map<Long, List<BudgetLine>> budgets = budgets(month, ledger);

        List<AccountState> accounts = new ArrayList<>();
        for (BankAccount account : accountRepository.findAllOrdered(currentUser.get())) {
            List<TermLine> incoming = new ArrayList<>();
            List<TermLine> outgoing = new ArrayList<>();
            for (TermService.Evaluated e : open) {
                PlannedItem item = e.item();
                BankAccount target = item.transferTarget();
                TermLine line = new TermLine(item.getId(), e.term().date(), e.term().dueDate(), item.getName(),
                        item.getAmount().abs(), null, item.getEntryMode() != EntryMode.AUTO, false);
                if (item.getAccount().getId().equals(account.getId())) {
                    (item.getAmount().signum() > 0 ? incoming : outgoing).add(line.with(target));
                } else if (target != null && target.getId().equals(account.getId())) {
                    incoming.add(line.with(item.getAccount()));
                }
            }
            for (Transaction t : later) {
                if (t.getAccount().getId().equals(account.getId())) {
                    TermService.Evaluated term = fulfilled.getOrDefault(t.getId(),
                            t.getTransferPeer() == null ? null : fulfilled.get(t.getTransferPeer().getId()));
                    (t.getAmount().signum() > 0 ? incoming : outgoing).add(new TermLine(
                            term == null ? null : term.item().getId(), term == null ? t.getDate() : term.term().date(),
                            t.getDate(), t.getDescription(), t.getAmount().abs(), null, false, true)
                            .with(t.getTransferPeer() == null ? null : t.getTransferPeer().getAccount()));
                }
            }
            accounts.add(state(account, balances.get(account.getId()), sorted(incoming), sorted(outgoing),
                    budgets.getOrDefault(account.getId(), List.of()), ledger, open, today));
        }
        List<GoalState> outside = ledger.goals().stream().filter(pot -> pot.goal().getAccount() == null)
                .map(pot -> goalState(pot, open, today, null)).toList();
        return new State(month, accounts, outside, ledger);
    }

    /** The state as if the booking were not there, for what a saving goal can pay of it (R102). */
    @Transactional
    public State loadWithout(Transaction booking) {
        BigDecimal amount = booking.getAmount();
        changeAmount(booking, BigDecimal.ZERO);
        State state = load();
        changeAmount(booking, amount);
        return state;
    }

    private void changeAmount(Transaction t, BigDecimal amount) {
        t.update(amount, t.getDescription(), t.getDate(), t.getCategory(), t.getAccount(), t.isTransfer());
        transactionRepository.flush();
    }

    private AccountState state(BankAccount account, BigDecimal balance, List<TermLine> incoming, List<TermLine> outgoing,
            List<BudgetLine> budgets, PotLedger ledger, List<TermService.Evaluated> open, LocalDate today) {
        LocalDate end = YearMonth.from(today).atEndOfMonth();
        List<Pot> pots = ledger.onAccount(account.getId(), end).toList();
        List<ReserveLine> reserves = pots.stream().filter(pot -> pot.kind() == PotKind.RESERVE)
                .map(pot -> reserveLine(pot, ledger, open, end)).filter(line -> line.amount().signum() > 0).toList();
        List<Pot> goals = pots.stream().filter(pot -> pot.kind() == PotKind.GOAL).toList();
        List<Flow> flows = new ArrayList<>();
        incoming.forEach(line -> flows.add(new Flow(line.dueDate(), line.amount())));
        outgoing.forEach(line -> flows.add(new Flow(line.dueDate(), line.amount().negate())));
        boolean forecast = balance != null && !account.isArchived();
        Result result = !forecast || account.getRole() == AccountRole.DEPOT ? null
                : AccountForecast.of(balance, flows, total(budgets.stream().map(BudgetLine::open).toList()),
                        total(reserves.stream().map(ReserveLine::amount).toList()),
                        goals.stream().map(pot -> new Goal(pot.goal().getId(), atMonthEnd(pot, open, end))).toList());
        BigDecimal limit = Objects.requireNonNullElse(account.limit(), BigDecimal.ZERO);
        return new AccountState(account, balance, result,
                forecast ? AccountForecast.shortage(balance, flows, limit, today) : null, incoming, outgoing, budgets,
                reserves, goals.stream().map(pot -> goalState(pot, open, today, result)).toList());
    }

    private static GoalState goalState(Pot pot, List<TermService.Evaluated> open, LocalDate today, Result result) {
        BigDecimal atMonthEnd = atMonthEnd(pot, open, YearMonth.from(today).atEndOfMonth());
        return new GoalState(pot.goal(), pot.standAt(today), atMonthEnd,
                result == null ? atMonthEnd : result.goals().get(pot.goal().getId()));
    }

    private static BigDecimal atMonthEnd(Pot pot, List<TermService.Evaluated> open, LocalDate end) {
        return AccountForecast.goalAtMonthEnd(pot.standAt(end), open.stream()
                .filter(e -> e.item().getSavingGoal() != null && e.item().getSavingGoal().getId().equals(pot.goal().getId()))
                .map(e -> e.item().getAmount().abs()).toList());
    }

    private static ReserveLine reserveLine(Pot pot, PotLedger ledger, List<TermService.Evaluated> open, LocalDate end) {
        PlannedItem item = pot.reserve().at(YearMonth.from(end));
        BigDecimal amount = AccountForecast.reserveAtMonthEnd(pot.standAt(end), open.stream()
                .filter(e -> e.item().getItemKey().equals(item.getItemKey())).map(e -> e.item().getAmount().abs()).toList());
        // One paid a few days early is not due any more
        Set<LocalDate> paid = ledger.terms().stream()
                .filter(e -> e.item().getItemKey().equals(item.getItemKey()) && !e.open())
                .map(e -> e.term().date()).collect(Collectors.toSet());
        LocalDate nextDue = item.schedule()
                .termsBetween(end.minusDays(TermSchedule.MAX_SHIFT_DAYS), end.plusMonths(NEXT_MONTHS)).stream()
                .filter(term -> !paid.contains(term)).map(item::dueDate).filter(due -> due.isAfter(end))
                .findFirst().orElse(null);
        return new ReserveLine(item.getItemKey(), item.getName(), amount, item.getAmount().abs(), nextDue);
    }

    /** R100: what is left of the budgets of the month per account; spent is what the budget itself paid (R90). */
    private Map<Long, List<BudgetLine>> budgets(YearMonth month, PotLedger ledger) {
        Map<Budget, BigDecimal> planned = new LinkedHashMap<>();
        Map<Long, String> names = new HashMap<>();
        Map<Budget, List<Long>> itemIds = new HashMap<>();
        for (PlannedItem item : itemRepository.findAllOf(currentUser.get())) {
            if (PlanCalculator.groupOf(item.data()) == Group.BUDGET && PlanCalculator.validIn(item.data(), month)) {
                Category category = item.getCategory().getCalculationCategory();
                names.put(category.getId(), category.getName());
                Budget key = new Budget(item.getAccount().getId(), category.getId(), BigDecimal.ZERO);
                planned.merge(key, item.getAmount().abs(), BigDecimal::add);
                itemIds.computeIfAbsent(key, k -> new ArrayList<>()).add(item.getId());
            }
        }
        if (planned.isEmpty()) {
            return Map.of();
        }
        Set<Long> fix = termService.fixIds(month.atDay(1), month.atEndOfMonth());
        Map<Long, BigDecimal> spent = new HashMap<>();
        transactionRepository.findCountedBetween(currentUser.get(), month.atDay(1), month.atEndOfMonth()).stream()
                .filter(t -> t.getCategory() != null && !fix.contains(t.getId()))
                .forEach(t -> spent.merge(t.getCategory().getCalculationCategory().getId(),
                        ledger.fromBudget(t).negate(), BigDecimal::add));
        List<Budget> budgets = planned.entrySet().stream()
                .map(e -> new Budget(e.getKey().accountId(), e.getKey().categoryId(), e.getValue())).toList();
        Map<Long, List<BudgetLine>> lines = new HashMap<>();
        AccountForecast.openBudgets(budgets, spent).forEach((budget, left) ->
                lines.computeIfAbsent(budget.accountId(), id -> new ArrayList<>()).add(new BudgetLine(
                        names.get(budget.categoryId()), budget.planned().setScale(2, RoundingMode.HALF_UP), left,
                        itemIds.get(new Budget(budget.accountId(), budget.categoryId(), BigDecimal.ZERO)))));
        lines.values().forEach(l -> l.sort(Comparator.comparing(BudgetLine::name, String.CASE_INSENSITIVE_ORDER)));
        return lines;
    }

    /** The page Konten, Meine Finanzen and the dialogs. */
    @Transactional(readOnly = true)
    public AccountForecastResponse forecast() {
        State state = load();
        List<AccountLine> lines = state.accounts().stream()
                // An archived account only for a goal that still lies there
                .filter(a -> !a.account().isArchived() || !a.goals().isEmpty())
                .map(a -> line(a, state.month())).toList();
        List<AccountState> counted = state.accounts().stream().filter(a -> a.result() != null).toList();
        int missing = (int) state.accounts().stream().filter(a -> a.balance() == null).count();
        return new AccountForecastResponse(state.month(), new Total(
                total(counted.stream().map(AccountState::balance).toList()),
                total(counted.stream().map(a -> a.result().monthEnd()).toList()),
                total(counted.stream().map(a -> a.result().free()).toList()), counted.size(), missing,
                total(counted.stream().map(a -> a.result().incoming()).toList()),
                total(counted.stream().map(a -> a.result().outgoing()).toList()),
                total(counted.stream().map(a -> a.result().openBudgets()).toList()),
                total(counted.stream().map(a -> a.result().reserves()).toList()),
                total(counted.stream().flatMap(a -> a.goals().stream()).map(GoalState::shown).toList())), lines,
                state.outside().stream().map(g -> goalLine(g, state.month())).toList());
    }

    private static AccountLine line(AccountState a, YearMonth month) {
        Result r = a.result();
        ForecastLine forecast = r == null ? null : new ForecastLine(new TermGroup(r.incoming(), a.incoming()),
                new TermGroup(r.outgoing(), a.outgoing()), new Budgets(r.openBudgets(), a.budgets()), r.monthEnd(),
                new Reserves(r.reserves(), a.reserves()), total(a.goals().stream().map(GoalState::shown).toList()), r.free(), shortage(a));
        return new AccountLine(a.account().getId(), a.account().getName(), a.account().getRole(), a.balance(), forecast,
                a.goals().stream().map(g -> goalLine(g, month)).toList());
    }

    private static ShortageLine shortage(AccountState a) {
        return a.shortage() == null ? null : new ShortageLine(a.shortage().from(), a.shortage().lowest(),
                Objects.requireNonNullElse(a.account().limit(), BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP));
    }

    private static GoalLine goalLine(GoalState g, YearMonth month) {
        SavingGoal goal = g.goal();
        BigDecimal target = goal.getTargetAmount();
        return new GoalLine(goal.getId(), goal.getName(), g.shown(), target, goal.getTargetDate(),
                SavingGoalNeed.monthly(target, g.shown(), goal.getTargetDate(), month),
                target != null && g.shown().compareTo(target) >= 0);
    }

    private static List<TermLine> sorted(List<TermLine> lines) {
        return lines.stream().sorted(Comparator.comparing(TermLine::dueDate).thenComparing(TermLine::name)).toList();
    }

    private static BigDecimal total(List<BigDecimal> amounts) {
        return amounts.stream().reduce(BigDecimal.ZERO, BigDecimal::add).setScale(2, RoundingMode.HALF_UP);
    }
}
