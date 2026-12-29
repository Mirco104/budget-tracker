package io.github.mirco104.budget.wealth;

import io.github.mirco104.budget.bankaccount.AccountRole;
import io.github.mirco104.budget.bankaccount.BankAccount;
import io.github.mirco104.budget.common.ConflictException;
import io.github.mirco104.budget.common.InvalidFieldException;
import io.github.mirco104.budget.common.NotFoundException;
import io.github.mirco104.budget.plan.EntryMode;
import io.github.mirco104.budget.plan.PlanService;
import io.github.mirco104.budget.plan.PlannedItem;
import io.github.mirco104.budget.plan.PlannedItemRepository;
import io.github.mirco104.budget.plan.PlannedItemRequest;
import io.github.mirco104.budget.plan.PlannedItemResponse;
import io.github.mirco104.budget.plan.RhythmUnit;
import io.github.mirco104.budget.plan.TermSchedule;
import io.github.mirco104.budget.plan.TermService;
import io.github.mirco104.budget.transaction.TransactionRepository;
import io.github.mirco104.budget.user.CurrentUser;
import io.github.mirco104.budget.user.User;
import io.github.mirco104.budget.user.WealthLevel;
import io.github.mirco104.budget.wealth.SavingsPlan.RunState;
import io.github.mirco104.budget.wealth.SavingsPlan.Share;
import io.github.mirco104.budget.wealth.SavingsPlan.Version;
import io.github.mirco104.budget.wealth.TradeService.TradeRequest;
import io.github.mirco104.budget.wealth.quote.QuoteRepository;
import jakarta.validation.Valid;
import jakarta.validation.Validator;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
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
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** R65, R79 to R82: savings plans with their split, the run of each term, the flow and the one-time investment. */
@Service
public class SavingsPlanService {

    /** How many runs back the page gets; open ones are never left out. */
    private static final int RUNS_SHOWN = 12;

    /** Far enough for the next term of the longest rhythm (52 months). */
    private static final int NEXT_MONTHS = 53;

    private final PlannedItemRepository itemRepository;
    private final SavingsPlanSplitRepository splitRepository;
    private final SavingsPlanRunRepository runRepository;
    private final AssetRepository assetRepository;
    private final AssetPriceRepository priceRepository;
    private final SecurityTradeRepository tradeRepository;
    private final TransactionRepository transactionRepository;
    private final QuoteRepository quoteRepository;
    private final TradeService tradeService;
    private final io.github.mirco104.budget.bankaccount.BankAccountRepository accountRepository;
    private final io.github.mirco104.budget.bankaccount.AccountOverviewService accountOverviewService;
    private final io.github.mirco104.budget.reserve.ReserveAccountService reserveAccountService;
    private final io.github.mirco104.budget.goal.SavingGoalService goalService;
    private final TermService termService;
    private final PlanService planService;
    private final Validator validator;
    private final CurrentUser currentUser;
    private final Clock clock;

    public SavingsPlanService(PlannedItemRepository itemRepository, SavingsPlanSplitRepository splitRepository,
            SavingsPlanRunRepository runRepository, AssetRepository assetRepository,
            AssetPriceRepository priceRepository, SecurityTradeRepository tradeRepository,
            TransactionRepository transactionRepository, QuoteRepository quoteRepository, TradeService tradeService,
            io.github.mirco104.budget.bankaccount.BankAccountRepository accountRepository,
            io.github.mirco104.budget.bankaccount.AccountOverviewService accountOverviewService,
            io.github.mirco104.budget.reserve.ReserveAccountService reserveAccountService,
            io.github.mirco104.budget.goal.SavingGoalService goalService,
            TermService termService, PlanService planService, Validator validator, CurrentUser currentUser, Clock clock) {
        this.planService = planService;
        this.validator = validator;
        this.termService = termService;
        this.reserveAccountService = reserveAccountService;
        this.goalService = goalService;
        this.accountRepository = accountRepository;
        this.accountOverviewService = accountOverviewService;
        this.itemRepository = itemRepository;
        this.splitRepository = splitRepository;
        this.runRepository = runRepository;
        this.assetRepository = assetRepository;
        this.priceRepository = priceRepository;
        this.tradeRepository = tradeRepository;
        this.transactionRepository = transactionRepository;
        this.quoteRepository = quoteRepository;
        this.tradeService = tradeService;
        this.currentUser = currentUser;
        this.clock = clock;
    }

    public record ShareResponse(long assetId, String assetName, Integer sri, BigDecimal amount, BigDecimal aboutUnits) {
    }

    /**
     * The run of one term (R79). Below TRADES an open one is a term whose money is booked; nobody confirms it. shortfall: what the depot cash lacks for an open run (R69), null when it is enough;
     * transferred: the amount of the booking that moved the money, null without one; inDepot: that booking brought it
     * to a depot of the app; depotName: the depot of the saving item at the term, null without one.
     */
    public record RunResponse(LocalDate date, RunState state, List<ShareResponse> shares, BigDecimal shortfall,
            BigDecimal transferred, boolean inDepot, String depotName) {
    }

    /** R80: a savings plan as it is from a later month on ("ab Januar 2027 in …"). */
    public record NextState(YearMonth from, String name, long accountId, String accountName, BigDecimal rate,
            RhythmUnit rhythmUnit, Integer rhythmCount, LocalDate anchorDate, Long depotAccountId, String depotName,
            List<ShareResponse> split, BigDecimal open) {
    }

    /**
     * monthly is the monthly share of the rate (P2), for the forecast (R66); depotAccountId and depotName the depot of
     * the saving item ("Auf Konto", R69), null without one; nextDate is the next run after today. changesFrom: the later
     * month from which a change of amount, rhythm, day, account or depot counts (R80), null when it counts at once; next:
     * how the plan goes on from the month of a coming change, null without one; until: its last month, null while it goes on.
     */
    public record PlanResponse(UUID itemKey, String name, long accountId, String accountName, BigDecimal rate,
            BigDecimal monthly, RhythmUnit rhythmUnit, Integer rhythmCount, LocalDate anchorDate,
            List<ShareResponse> split, BigDecimal open, List<RunResponse> runs, Long depotAccountId, String depotName,
            LocalDate nextDate, YearMonth changesFrom, NextState next, YearMonth until) {
    }

    /** A part of the split of a savings plan per month (flow). */
    public record FlowPart(long assetId, String name, BigDecimal monthly) {
    }

    /** A savings plan in the flow: its monthly share, the parts per asset and what is open. */
    public record FlowPlan(UUID itemKey, String name, BigDecimal monthly, List<FlowPart> parts, BigDecimal open) {
    }

    public enum PotKind {
        RESERVE, GOAL
    }

    /** A Spartopf (R51): monthly rate, balance today, goal amount of a saving goal (null for a reserve or none). */
    public record PotResponse(String key, String name, PotKind kind, BigDecimal monthly, BigDecimal balance,
            BigDecimal goal) {
    }

    /**
     * A Sparrate that is only set aside (R80); targetAccountName is the account its money arrives on (R69), null for
     * "nicht in der App"; goalName names the saving goal whose Spartopf it fills, else null.
     * changesFrom as in PlanResponse; next is set when it is invested from a coming month on.
     */
    public record RateResponse(UUID itemKey, String name, long accountId, String accountName,
            String targetAccountName, BigDecimal rate, BigDecimal monthly, RhythmUnit rhythmUnit, Integer rhythmCount,
            LocalDate anchorDate, String goalName,
            YearMonth changesFrom, NextState next) {
    }

    /** R80, R81: what is saved in the month (SavingRateFlow), with the savings plans, other Sparraten and Spartöpfe. */
    public record FlowResponse(BigDecimal rate, BigDecimal plans, BigDecimal aside, BigDecimal pots,
            List<FlowPlan> planList, List<RateResponse> rateList, List<PotResponse> potList) {
    }

    public record ShareRequest(@NotNull(message = "Bitte eine Anlage wählen.") Long assetId,
            @NotNull(message = "Bitte einen Betrag eintragen.")
            @Positive(message = "Der Betrag muss größer als 0 sein.")
            @Digits(integer = 17, fraction = 2, message = "Der Betrag hat höchstens 2 Nachkommastellen.")
            BigDecimal amount) {
    }

    /**
     * R80: a savings plan with everything in one. itemKey names the Sparrate to invest, null for a new one; validFrom
     * is the first month of a new one, null for the current one; from when a change counts is decided here. The fields of the saving item are checked by
     * PlannedItemRequest; category, saving goal and the way it is entered stay as they are.
     * Without shares (null, R83) the split stays as it is; a lower rate cuts its parts when it is read (R81).
     */
    public record PlanRequest(UUID itemKey, String name, BigDecimal amount, RhythmUnit rhythmUnit, Integer rhythmCount,
            LocalDate anchorDate, Long accountId, Long depotAccountId, YearMonth validFrom,
            List<@Valid ShareRequest> shares) {
    }

    public record BuyRequest(@NotNull(message = "Bitte eine Anlage wählen.") Long assetId,
            @NotNull(message = "Bitte die Stück eintragen.")
            @Positive(message = "Die Stückzahl muss größer als 0 sein.")
            @Digits(integer = 11, fraction = 8, message = "Die Stückzahl hat höchstens 8 Nachkommastellen.")
            BigDecimal units) {
    }

    public record RunRequest(@NotNull(message = "Bitte einen Termin wählen.") LocalDate date,
            @NotNull(message = "Bitte ausgeführt oder ausgesetzt wählen.") RunState state,
            List<@Valid BuyRequest> buys) {
    }

    public record PartRequest(@NotNull(message = "Bitte eine Anlage wählen.") Long assetId,
            @Positive(message = "Der Betrag muss größer als 0 sein.") BigDecimal euro,
            @Positive(message = "Der Anteil muss größer als 0 sein.") BigDecimal percent) {
    }

    public record DistributionRequest(@NotNull(message = "Bitte einen Betrag eintragen.")
            @Positive(message = "Der Betrag muss größer als 0 sein.") BigDecimal amount,
            @NotNull List<@Valid PartRequest> parts) {
    }

    public record DistributionResponse(List<ShareResponse> amounts, BigDecimal open) {
    }

    public record DistributionBuy(@NotNull(message = "Bitte eine Anlage wählen.") Long assetId,
            @NotNull(message = "Bitte einen Betrag eintragen.")
            @Positive(message = "Der Betrag muss größer als 0 sein.")
            @Digits(integer = 17, fraction = 2, message = "Der Betrag hat höchstens 2 Nachkommastellen.")
            BigDecimal amount,
            @NotNull(message = "Bitte die Stück eintragen.")
            @Positive(message = "Die Stückzahl muss größer als 0 sein.")
            @Digits(integer = 11, fraction = 8, message = "Die Stückzahl hat höchstens 8 Nachkommastellen.")
            BigDecimal units) {
    }

    /** R82: the purchases of a one-time investment, paid from the cash of the depot. */
    public record DistributionBuysRequest(@NotNull(message = "Bitte ein Depot wählen.") Long depotAccountId,
            @NotEmpty(message = "Bitte mindestens eine Anlage wählen.") List<@Valid DistributionBuy> buys) {
    }

    @Transactional(readOnly = true)
    public List<PlanResponse> list() {
        User owner = currentUser.get();
        LocalDate today = LocalDate.now(clock);
        YearMonth month = YearMonth.from(today);
        Map<UUID, List<PlannedItem>> items = savingItemsByKey();
        Map<UUID, List<Version>> splits = splitsByKey();
        Map<UUID, Set<LocalDate>> answered = answeredTerms(today);
        Map<UUID, List<SavingsPlan.Answer>> answers = runRepository.findAllOf(owner).stream()
                .collect(Collectors.groupingBy(SavingsPlanRun::getItemKey,
                        Collectors.mapping(SavingsPlanRun::toAnswer, Collectors.toList())));
        Map<Long, Map<Long, LocalDate>> holdings = tradeRepository.lastHoldings(owner);
        Prices prices = prices(today);
        Map<Long, BigDecimal> cash = new HashMap<>();
        accountOverviewService.groups().stream().flatMap(g -> g.accounts().stream())
                .forEach(line -> cash.put(line.id(), line.balance()));

        List<PlanResponse> plans = new ArrayList<>();
        for (Map.Entry<UUID, List<PlannedItem>> entry : items.entrySet()) {
            YearMonth shown = firstMonth(entry.getValue(), month);
            PlannedItem current = versionAt(entry.getValue(), shown);
            if (current.getValidTo() != null && current.getValidTo().isBefore(month)) {
                continue;
            }
            List<Version> versions = splits.getOrDefault(entry.getKey(), List.of());
            List<Share> split = SavingsPlan.fit(current.getAmount(), splitOf(current, versions, shown));
            if (!invests(current, split)) {
                continue;
            }
            List<SavingsPlan.Answer> given = answers.getOrDefault(entry.getKey(), List.of());
            Set<LocalDate> skipped = termService.skippedDates(entry.getKey());
            List<RunResponse> runs;
            if (!confirms()) {
                // R83: the last terms stay visible, also without a split
                List<LocalDate> terms = terms(entry.getValue(), LocalDate.MIN, today).stream()
                        .filter(term -> invests(versionAt(entry.getValue(), YearMonth.from(term)), versions,
                                YearMonth.from(term))).toList();
                runs = runs(SavingsPlan.terms(terms.subList(Math.max(0, terms.size() - RUNS_SHOWN), terms.size()), versions,
                                given, skipped), entry.getKey(), entry.getValue(), prices, cash, today).stream()
                        .filter(run -> run.state() != RunState.OPEN || run.transferred() != null).toList();
            } else {
                runs = versions.isEmpty() ? List.of() : runs(asked(entry.getValue(), holdings, SavingsPlan.runs(
                                purchaseTerms(entry.getValue(), versions.get(0).validFrom().atDay(1), today), versions, given,
                                skipped)),
                        entry.getKey(), entry.getValue(), prices, cash, today);
            }
            YearMonth held = held(entry.getValue(), answered.getOrDefault(entry.getKey(), Set.of()), today);
            NextState next = next(entry.getValue(), versions, coming(entry.getValue(), versions, shown, held), prices);
            YearMonth until = Stream.iterate(shown, m -> !m.isAfter(shown) || m.isBefore(held), m -> m.plusMonths(1))
                    .filter(m -> covering(entry.getValue(), m.plusMonths(1))
                            .filter(v -> invests(v, versions, m.plusMonths(1))).isEmpty())
                    .findFirst().orElse(null);
            plans.add(new PlanResponse(entry.getKey(), current.getName(), current.getAccount().getId(),
                    current.getAccount().getName(), current.getAmount().abs(), monthly(current), current.getRhythmUnit(),
                    current.getRhythmCount(), current.getAnchorDate(), shares(split, prices),
                    SavingsPlan.open(current.getAmount(), split), runs,
                    idOf(current.targetDepot()), nameOf(current.targetDepot()),
                    terms(entry.getValue(), today.plusDays(1), today.plusMonths(NEXT_MONTHS)).stream()
                            // The Sparrate goes on after the last month of the savings plan, its purchases do not
                            .filter(term -> until == null || !YearMonth.from(term).isAfter(until)).findFirst().orElse(null),
                    changesFrom(entry.getValue(), versions, answered.getOrDefault(entry.getKey(), Set.of()), today),
                    next, until));
        }
        return plans;
    }

    /** R79: the runs without the open ones nobody has to answer: their purchase is already in the holdings of the depot. */
    private List<SavingsPlan.Run> asked(List<PlannedItem> items, Map<Long, Map<Long, LocalDate>> holdings,
            List<SavingsPlan.Run> runs) {
        return runs.stream().filter(run -> run.state() != RunState.OPEN || !held(items, holdings, run)).toList();
    }

    private boolean confirms() {
        return currentUser.get().getWealthLevel() == WealthLevel.TRADES;
    }

    private static boolean held(List<PlannedItem> items, Map<Long, Map<Long, LocalDate>> holdings, SavingsPlan.Run run) {
        BankAccount depot = versionAt(items, YearMonth.from(run.date())).planDepot();
        return depot != null && SavingsPlan.held(run.shares(), holdings.getOrDefault(depot.getId(), Map.of()), run.date());
    }

    private Map<UUID, List<PlannedItem>> savingItemsByKey() {
        return itemRepository.findAllOf(currentUser.get()).stream()
                .filter(PlannedItem::isSaving)
                .collect(Collectors.groupingBy(PlannedItem::getItemKey, LinkedHashMap::new, Collectors.toList()));
    }

    private Map<UUID, List<Version>> splitsByKey() {
        Map<UUID, List<Version>> versions = new HashMap<>();
        splitRepository.findAllOf(currentUser.get()).stream()
                .collect(Collectors.groupingBy(SavingsPlanSplit::getItemKey))
                .forEach((key, rows) -> versions.put(key, SavingsPlanSplit.versions(rows)));
        return versions;
    }

    /** The assets of the user with their price of the day. */
    private record Prices(Map<Long, Asset> assets, Map<Long, BigDecimal> prices) {
    }

    private Prices prices(LocalDate today) {
        User owner = currentUser.get();
        Map<Long, Asset> assets = assetRepository.findByOwnerOrderByNameAsc(owner).stream()
                .collect(Collectors.toMap(Asset::getId, a -> a));
        Positions positions = Positions.load(owner, priceRepository, tradeRepository, transactionRepository,
                assetRepository, quoteRepository);
        Map<Long, BigDecimal> prices = new HashMap<>();
        assets.values().forEach(a -> prices.put(a.getId(), dayPrice(positions.of(a, today))));
        return new Prices(assets, prices);
    }

    /**
     * R80: the month after the last one with a term up to today or an answered one, or the next month when a coming
     * state waits there already, which is then the one to change; null when a change counts at once.
     */
    private static YearMonth changesFrom(List<PlannedItem> items, List<Version> versions, Set<LocalDate> answered,
            LocalDate today) {
        YearMonth month = YearMonth.from(today);
        YearMonth held = held(items, answered, today);
        if (!held.equals(month)) {
            return held;
        }
        return coming(items, versions, firstMonth(items, month), held);
    }

    /** SavingsPlanChange.month over the terms from the current month to the last answered one. */
    private static YearMonth held(List<PlannedItem> items, Set<LocalDate> answered, LocalDate today) {
        YearMonth month = YearMonth.from(today);
        LocalDate last = answered.stream().max(Comparator.naturalOrder())
                .filter(d -> d.isAfter(month.atEndOfMonth())).orElse(month.atEndOfMonth());
        return SavingsPlanChange.month(terms(items, month.atDay(1), last), answered, today);
    }

    /**
     * R80: the month from which the savings plan goes on differently, up to the one a change waits for (held), at least
     * the month after first; the last one, which is the one "Ändern" shows. Null without one.
     */
    private static YearMonth coming(List<PlannedItem> items, List<Version> versions, YearMonth first, YearMonth held) {
        for (YearMonth m = held.isAfter(first) ? held : first.plusMonths(1); m.isAfter(first); m = m.minusMonths(1)) {
            if (comes(items, versions, m.minusMonths(1))) {
                return m;
            }
        }
        return null;
    }

    /** The terms from the current month on that are paid, bought or skipped, per item. */
    private Map<UUID, Set<LocalDate>> answeredTerms(LocalDate today) {
        return termService.doneTermsFrom(YearMonth.from(today).atDay(1));
    }

    /** R80: whether a savings plan is different from the month after the given one on, or starts or ends there. */
    private static boolean comes(List<PlannedItem> items, List<Version> versions, YearMonth month) {
        YearMonth from = month.plusMonths(1);
        PlannedItem next = covering(items, from).orElse(null);
        if (next == null) {
            return false;
        }
        PlannedItem now = versionAt(items, month);
        List<Share> before = SavingsPlan.fit(now.getAmount(), splitOf(now, versions, month));
        List<Share> after = SavingsPlan.fit(next.getAmount(), splitOf(next, versions, from));
        return (invests(now, before) || invests(next, after)) && !(next.getName().equals(now.getName())
                && state(next).same(state(now), from) && Set.copyOf(after).equals(Set.copyOf(before)));
    }

    /** R80: the state from the coming month on; null without one or when it is not invested then. */
    private NextState next(List<PlannedItem> items, List<Version> versions, YearMonth from, Prices prices) {
        if (from == null) {
            return null;
        }
        PlannedItem next = covering(items, from).orElseThrow();
        List<Share> split = SavingsPlan.fit(next.getAmount(), splitOf(next, versions, from));
        if (!invests(next, split)) {
            return null;
        }
        BankAccount depot = next.targetDepot();
        return new NextState(from, next.getName(), next.getAccount().getId(), next.getAccount().getName(),
                next.getAmount().abs(), next.getRhythmUnit(), next.getRhythmCount(), next.getAnchorDate(),
                idOf(depot), nameOf(depot),
                shares(split, prices), SavingsPlan.open(next.getAmount(), split));
    }

    private static SavingsPlanChange.State state(PlannedItem item) {
        return new SavingsPlanChange.State(item.getAmount(), item.getRhythmUnit(), item.getRhythmCount(),
                item.getAnchorDate(), item.getAccount().getId(), idOf(item.getTargetAccount()));
    }

    /** R80: a Sparrate is invested when it goes to a depot, lies on one or has a split; never one to a savings account. */
    private static boolean invests(PlannedItem item, List<Share> split) {
        return item.planDepot() != null || !split.isEmpty();
    }

    private static boolean invests(PlannedItem item, List<Version> versions, YearMonth month) {
        return invests(item, splitOf(item, versions, month));
    }

    /** The split of the item version in the month; one that goes to a savings account buys nothing (decision 144). */
    private static List<Share> splitOf(PlannedItem item, List<Version> versions, YearMonth month) {
        return item.setsAside() ? List.of() : SavingsPlan.splitAt(versions, month);
    }

    private static Long idOf(BankAccount account) {
        return account == null ? null : account.getId();
    }

    private static String nameOf(BankAccount account) {
        return account == null ? null : account.getName();
    }

    private static boolean onDepot(BankAccount account) {
        return account.getRole() == AccountRole.DEPOT;
    }

    private List<RunResponse> runs(List<SavingsPlan.Run> all, UUID itemKey, List<PlannedItem> items,
            Prices prices, Map<Long, BigDecimal> cash, LocalDate today) {
        List<SavingsPlan.Run> shown = IntStream.range(0, all.size())
                .filter(i -> i < RUNS_SHOWN || all.get(i).state() == RunState.OPEN).mapToObj(all::get).toList();
        if (shown.isEmpty()) {
            return List.of();
        }
        // P5: whether the money of a term is booked
        Map<LocalDate, TermService.Evaluated> booked = termService.terms(shown.get(shown.size() - 1).date(), today).stream()
                .filter(e -> e.item().getItemKey().equals(itemKey) && e.transactionId() != null)
                .collect(Collectors.toMap(e -> e.term().date(), e -> e, (a, b) -> a));
        return shown.stream().map(run -> {
            TermService.Evaluated term = booked.get(run.date());
            PlannedItem item = versionAt(items, YearMonth.from(run.date()));
            List<Share> shares = SavingsPlan.fit(item.getAmount(), run.shares());
            return new RunResponse(run.date(), run.state(), shares(shares, prices),
                    run.state() == RunState.OPEN && confirms() ? shortfall(shares, items, run.date(), cash) : null,
                    term == null ? null : term.bookedAmount().abs(), term != null && term.inDepot(),
                    nameOf(item.targetDepot()));
        }).toList();
    }

    /** R80, R81: what is saved in the month, invested or set aside, with the Spartöpfe (R51). */
    @Transactional(readOnly = true)
    public FlowResponse flow() {
        LocalDate today = LocalDate.now(clock);
        YearMonth month = YearMonth.from(today);
        List<PlanResponse> plans = list();
        java.util.Set<UUID> planKeys = plans.stream().map(PlanResponse::itemKey).collect(Collectors.toSet());
        Map<UUID, List<PlannedItem>> items = savingItemsByKey();
        Map<UUID, List<Version>> splits = splitsByKey();
        Map<UUID, Set<LocalDate>> answered = answeredTerms(today);
        Prices prices = prices(today);
        List<SavingRateFlow.Item> flowItems = new ArrayList<>();
        List<RateResponse> rateList = new ArrayList<>();
        for (Map.Entry<UUID, List<PlannedItem>> entry : items.entrySet()) {
            // Only the version valid in the month counts (P2)
            covering(entry.getValue(), month)
                    .ifPresent(v -> {
                        boolean plan = planKeys.contains(entry.getKey());
                        flowItems.add(new SavingRateFlow.Item(entry.getKey(), monthly(v), plan,
                                v.getSavingGoal() == null ? null : v.getSavingGoal().getId()));
                        if (!plan) {
                            rateList.add(new RateResponse(entry.getKey(), v.getName(), v.getAccount().getId(),
                                    v.getAccount().getName(), nameOf(v.transferTarget()), v.getAmount().abs(),
                                    monthly(v).setScale(2, RoundingMode.HALF_UP), v.getRhythmUnit(), v.getRhythmCount(),
                                    v.getAnchorDate(), v.getSavingGoal() == null ? null : v.getSavingGoal().getName(),
                                    changesFrom(entry.getValue(), splits.getOrDefault(entry.getKey(), List.of()),
                                            answered.getOrDefault(entry.getKey(), Set.of()), today),
                                    next(entry.getValue(), splits.getOrDefault(entry.getKey(), List.of()),
                                            coming(entry.getValue(), splits.getOrDefault(entry.getKey(), List.of()), month,
                                                    held(entry.getValue(), answered.getOrDefault(entry.getKey(), Set.of()), today)),
                                            prices)));
                        }
                    });
        }
        List<io.github.mirco104.budget.reserve.ReserveCalculator.Pot> reserves = reserveAccountService.groups().stream()
                .flatMap(g -> g.pots().stream()).toList();
        SavingRateFlow.Flow flow = SavingRateFlow.of(flowItems,
                reserves.stream().map(io.github.mirco104.budget.reserve.ReserveCalculator.Pot::monthly).toList());

        List<FlowPlan> planList = new ArrayList<>();
        for (PlanResponse plan : plans) {
            // Only plans that count in the month (P2): their monthly share as in the flow
            BigDecimal monthly = flowItems.stream().filter(i -> i.itemKey().equals(plan.itemKey()))
                    .map(SavingRateFlow.Item::monthly).findFirst().orElse(null);
            if (monthly == null) {
                continue;
            }
            List<BigDecimal> parts = SavingRateFlow.monthlyParts(plan.rate(), monthly,
                    plan.split().stream().map(ShareResponse::amount).toList());
            List<FlowPart> flowParts = new ArrayList<>();
            for (int i = 0; i < parts.size(); i++) {
                ShareResponse share = plan.split().get(i);
                flowParts.add(new FlowPart(share.assetId(), share.assetName(), parts.get(i)));
            }
            planList.add(new FlowPlan(plan.itemKey(), plan.name(), monthly.setScale(2, RoundingMode.HALF_UP), flowParts,
                    SavingRateFlow.open(monthly, parts)));
        }

        List<PotResponse> potList = new ArrayList<>();
        reserves.forEach(pot -> potList.add(new PotResponse("R:" + pot.itemId(), pot.name(), PotKind.RESERVE,
                pot.monthly().setScale(2, RoundingMode.HALF_UP), pot.balance().setScale(2, RoundingMode.HALF_UP), null)));
        Map<Long, BigDecimal> goalMonthly = SavingRateFlow.goalMonthly(flowItems);
        goalService.findAll().forEach(goal -> potList.add(new PotResponse("G:" + goal.id(), goal.name(), PotKind.GOAL,
                goalMonthly.getOrDefault(goal.id(), BigDecimal.ZERO.setScale(2)),
                goal.saved().setScale(2, RoundingMode.HALF_UP),
                goal.targetAmount() == null || goal.targetAmount().signum() == 0 ? null : goal.targetAmount())));
        return new FlowResponse(flow.rate(), flow.plans(), flow.aside(), flow.pots(), planList, rateList, potList);
    }

    private static BigDecimal monthly(PlannedItem item) {
        return item.getRhythmUnit() == null ? item.getAmount().abs()
                : io.github.mirco104.budget.plan.PlanCalculator.monthlyShare(item.getAmount().abs(),
                        item.getRhythmUnit(), item.getRhythmCount());
    }

    /** R80: a new savings plan, from a Sparrate of the plan (itemKey) or with a new one. */
    @Transactional
    public List<PlanResponse> create(PlanRequest request) {
        if (request.itemKey() == null) {
            return save(null, request);
        }
        List<PlannedItem> versions = lockedItems(request.itemKey());
        if (versions.isEmpty()) {
            throw new InvalidFieldException("itemKey", "Die Sparrate existiert nicht.");
        }
        return save(versions, request);
    }

    @Transactional
    public List<PlanResponse> update(UUID itemKey, PlanRequest request) {
        lockedItems(itemKey);
        return save(items(itemKey), request);
    }

    /**
     * R80: a new item starts in its month. A change of amount, rhythm, day, account or depot counts from the month
     * SavingsPlanChange says; only the split or the name to change counts at once. Once a coming state exists, only that
     * one is changed.
     */
    private List<PlanResponse> save(List<PlannedItem> versions, PlanRequest request) {
        LocalDate today = LocalDate.now(clock);
        YearMonth month = YearMonth.from(today);
        checkDepot(request.depotAccountId());
        if (versions == null) {
            YearMonth from = request.validFrom() == null ? month : request.validFrom();
            // R35: in stage 1 the app enters nothing; null takes the default of a saving item
            PlannedItemRequest item = checked(new PlannedItemRequest(request.name(), request.amount(), true, null,
                    request.accountId(), request.rhythmUnit(), request.rhythmCount(), request.anchorDate(),
                    currentUser.get().getIstStage() == 1 ? EntryMode.MANUAL : null, false, from, null,
                    request.depotAccountId()));
            Map<Asset, BigDecimal> split = request.shares() == null ? Map.of() : split(request.shares(), item.amount());
            saveSplit(checkInvested(planService.create(item)).itemKey(), from, split);
            return list();
        }
        YearMonth first = firstMonth(versions, month);
        PlannedItem now = versionAt(versions, first);
        List<Version> splits = splitVersions(now.getItemKey());
        Set<LocalDate> answered = answeredTerms(today).getOrDefault(now.getItemKey(), Set.of());
        YearMonth changes = changesFrom(versions, splits, answered, today);
        YearMonth later = changes == null ? first : changes;
        checked(itemOf(now, request, later));
        SavingsPlanChange.State wanted = new SavingsPlanChange.State(request.amount(), request.rhythmUnit(),
                request.rhythmCount(), request.anchorDate(),
                request.accountId() != null ? request.accountId()
                        : accountRepository.findByOwnerAndDefaultAccountTrue(currentUser.get()).orElseThrow().getId(),
                request.depotAccountId());
        boolean coming = coming(versions, splits, first, held(versions, answered, today)) != null;
        YearMonth from = !coming && wanted.same(state(now), first) ? first : later;
        Map<Asset, BigDecimal> split = request.shares() == null ? null : split(request.shares(), request.amount());

        PlannedItem at = versionAt(versions, from);
        if (!coming && at.getValidFrom().isAfter(first)) {
            // The dialog showed the current month: what the user changed there counts, the rest of the coming month stays
            PlannedItemRequest shown = itemOf(now, first);
            PlannedItemRequest old = itemOf(at, at.getValidFrom());
            SavingsPlanChange.State before = state(at);
            YearMonth start = at.getValidFrom().isAfter(from) ? at.getValidFrom() : from;
            boolean newTerms = !wanted.sameTerms(state(now), first);
            PlannedItemRequest mixed = checked(new PlannedItemRequest(
                    request.name().equals(shown.name()) ? old.name() : request.name(),
                    request.amount().compareTo(shown.amount().abs()) == 0 ? old.amount() : request.amount(), true,
                    old.categoryId(), wanted.accountId() == shown.accountId() ? old.accountId() : request.accountId(),
                    newTerms ? request.rhythmUnit() : old.rhythmUnit(),
                    newTerms ? request.rhythmCount() : old.rhythmCount(),
                    newTerms ? request.anchorDate() : old.anchorDate(), old.entryMode(), old.workdaysOnly(),
                    start, old.savingGoalId(),
                    Objects.equals(request.depotAccountId(), shown.targetAccountId()) ? old.targetAccountId()
                            : request.depotAccountId()));
            checkInvested(planService.update(at.getId(), mixed));
            carryOver(versions, old, before, new PlanRequest(null, mixed.name(), mixed.amount(), mixed.rhythmUnit(),
                    mixed.rhythmCount(), mixed.anchorDate(), mixed.accountId(), mixed.targetAccountId(), null, List.of()),
                    start);
        } else {
            PlannedItemRequest before = itemOf(at, from);
            SavingsPlanChange.State state = state(at);
            checkInvested(planService.update(at.getId(), itemOf(at, request, from)));
            carryOver(versions, before, state, request, from);
        }
        if (split != null) {
            saveSplit(now.getItemKey(), from, split);
        }
        return list();
    }

    /** Later versions made in the plan keep only what they change themselves; the rest follows the new values. */
    private void carryOver(List<PlannedItem> versions, PlannedItemRequest before, SavingsPlanChange.State state,
            PlanRequest request, YearMonth from) {
        for (PlannedItem v : versions) {
            if (!v.getValidFrom().isAfter(from)) {
                continue;
            }
            PlannedItemRequest old = itemOf(v, v.getValidFrom());
            boolean sameRhythm = state(v).sameTerms(state, v.getValidFrom());
            checkInvested(planService.update(v.getId(), new PlannedItemRequest(
                    old.name().equals(before.name()) ? request.name() : old.name(),
                    old.amount().compareTo(before.amount()) == 0 ? request.amount() : old.amount(), true,
                    old.categoryId(), old.accountId().equals(before.accountId()) ? request.accountId() : old.accountId(),
                    sameRhythm ? request.rhythmUnit() : old.rhythmUnit(),
                    sameRhythm ? request.rhythmCount() : old.rhythmCount(),
                    sameRhythm ? request.anchorDate() : old.anchorDate(), old.entryMode(), old.workdaysOnly(),
                    old.validFrom(), old.savingGoalId(),
                    Objects.equals(old.targetAccountId(), before.targetAccountId()) ? request.depotAccountId()
                            : old.targetAccountId())));
        }
    }

    /** The version as a request from the month on. */
    private static PlannedItemRequest itemOf(PlannedItem v, YearMonth from) {
        return new PlannedItemRequest(v.getName(), v.getAmount(), true,
                v.getCategory() == null ? null : v.getCategory().getId(), v.getAccount().getId(), v.getRhythmUnit(),
                v.getRhythmCount(), v.getAnchorDate(), v.getEntryMode(), v.isWorkdaysOnly(), from,
                v.getSavingGoal() == null ? null : v.getSavingGoal().getId(),
                idOf(v.getTargetAccount()));
    }

    /** The version with the values of the dialog; category, saving goal and the way it is entered stay. */
    private static PlannedItemRequest itemOf(PlannedItem v, PlanRequest request, YearMonth from) {
        PlannedItemRequest old = itemOf(v, from);
        return new PlannedItemRequest(request.name(), request.amount(), true, old.categoryId(), request.accountId(),
                request.rhythmUnit(), request.rhythmCount(), request.anchorDate(), old.entryMode(), old.workdaysOnly(),
                from, old.savingGoalId(), request.depotAccountId());
    }

    private PlannedItemRequest checked(PlannedItemRequest item) {
        validator.validate(item).stream().findFirst().ifPresent(v -> {
            throw new InvalidFieldException(v.getPropertyPath().toString(), v.getMessage());
        });
        return item;
    }

    private PlannedItemResponse checkInvested(PlannedItemResponse saved) {
        if (saved.targetAccountId() == null && !onDepot(accountRepository.findById(saved.accountId()).orElseThrow())) {
            throw new InvalidFieldException("depotAccountId", "Bitte ein Depot wählen.");
        }
        return saved;
    }

    /** R15: a depot of the user that is still in use, or none. */
    private void checkDepot(Long id) {
        if (id != null && accountRepository.findByIdAndOwner(id, currentUser.get())
                .filter(a -> onDepot(a) && !a.isArchived()).isEmpty()) {
            throw new InvalidFieldException("depotAccountId", "Bitte ein Depot wählen.");
        }
    }

    private List<Version> splitVersions(UUID itemKey) {
        return SavingsPlanSplit.versions(splitRepository.findOf(currentUser.get(), itemKey));
    }

    /** R65: the amount per asset; more than the rate is an error. */
    private Map<Asset, BigDecimal> split(List<ShareRequest> requested, BigDecimal rate) {
        Map<Asset, BigDecimal> split = new LinkedHashMap<>();
        for (ShareRequest s : requested) {
            Asset asset = assetRepository.findByIdAndOwner(s.assetId(), currentUser.get())
                    .orElseThrow(() -> new InvalidFieldException("shares", "Die Anlage existiert nicht."));
            if (split.put(asset, s.amount().setScale(2, RoundingMode.HALF_UP)) != null) {
                throw new InvalidFieldException("shares", "Jede Anlage nur einmal.");
            }
        }
        try {
            SavingsPlan.open(rate, split.entrySet().stream().map(e -> new Share(e.getKey().getId(), e.getValue())).toList());
        } catch (IllegalArgumentException e) {
            throw new InvalidFieldException("shares", "Es ist mehr verteilt als der Betrag.");
        }
        return split;
    }

    /** R65: the split from a month on, instead of every later one; an empty one ends the split before. */
    private void saveSplit(UUID itemKey, YearMonth from, Map<Asset, BigDecimal> split) {
        User owner = currentUser.get();
        LocalDate start = from.atDay(1);
        for (SavingsPlanSplit s : splitRepository.findOf(owner, itemKey)) {
            if (!s.getValidFrom().isBefore(start)) {
                splitRepository.delete(s);
            } else if (split.isEmpty()) {
                s.endBefore(from);
            }
        }
        split.forEach((asset, amount) -> splitRepository.save(new SavingsPlanSplit(owner, itemKey, start, asset, amount)));
    }

    /**
     * R80: "Nur zur Seite legen": without split from the month a change counts, and to the savings account instead of the
     * depot (null: "nicht in der App"); the item stays in the plan.
     */
    @Transactional
    public List<PlanResponse> remove(UUID itemKey, Long targetAccountId) {
        LocalDate today = LocalDate.now(clock);
        // R15: a savings account of the user that is still in use, or none
        if (targetAccountId != null && accountRepository.findByIdAndOwner(targetAccountId, currentUser.get())
                .filter(a -> a.getRole() == AccountRole.SAVINGS && !a.isArchived()).isEmpty()) {
            throw new InvalidFieldException("targetAccountId", "Bitte ein Sparkonto wählen.");
        }
        lockedItems(itemKey);
        List<PlannedItem> versions = items(itemKey);
        YearMonth later = changesFrom(versions, splitVersions(itemKey),
                answeredTerms(today).getOrDefault(itemKey, Set.of()), today);
        YearMonth from = later == null ? YearMonth.from(today) : later;
        for (PlannedItem v : versions) {
            if (v.getValidTo() != null && v.getValidTo().isBefore(from)) {
                continue;
            }
            // One that goes to a savings account from a later month on stays as it is
            if (v.setsAside()) {
                continue;
            }
            if (onDepot(v.getAccount())) {
                throw new ConflictException("Das Konto der Sparrate ist ein Depot.");
            }
            if (!Objects.equals(idOf(v.getTargetAccount()), targetAccountId)) {
                PlannedItemRequest old = itemOf(v, v.getValidFrom().isAfter(from) ? v.getValidFrom() : from);
                planService.update(v.getId(), new PlannedItemRequest(old.name(), old.amount(), true, old.categoryId(),
                        old.accountId(), old.rhythmUnit(), old.rhythmCount(), old.anchorDate(), old.entryMode(),
                        old.workdaysOnly(), old.validFrom(), old.savingGoalId(), targetAccountId));
            }
        }
        saveSplit(itemKey, from, Map.of());
        return list();
    }

    /** R79: confirm the run of a term with the units of each buy, or skip it. */
    @Transactional
    public List<PlanResponse> run(UUID itemKey, RunRequest request) {
        User owner = currentUser.get();
        LocalDate date = request.date();
        List<PlannedItem> items = items(itemKey);
        List<Version> versions = splitVersions(itemKey);
        List<LocalDate> term = date.isAfter(LocalDate.now(clock)) ? List.of() : purchaseTerms(items, date, date);
        SavingsPlan.Run run = SavingsPlan.runs(term, versions,
                        runRepository.find(owner, itemKey, date).map(SavingsPlanRun::toAnswer).stream().toList(),
                        termService.skippedDates(itemKey)).stream()
                .findFirst()
                .orElseThrow(() -> new InvalidFieldException("date", "An diesem Tag ist keine Ausführung fällig."));
        if (run.state() != RunState.OPEN) {
            throw new ConflictException(run.state() == RunState.DONE ? "Die Käufe sind schon eingetragen."
                    : "Diese Ausführung ist ausgesetzt.");
        }
        if (!confirms()) {
            throw new ConflictException("Käufe bestätigst du nur mit der Genauigkeit „Käufe“.");
        }
        if (held(items, tradeRepository.lastHoldings(owner), run)) {
            throw new ConflictException("Der Kauf steckt schon im eingetragenen Bestand.");
        }
        if (request.state() == RunState.OPEN) {
            throw new InvalidFieldException("state", "Bitte ausgeführt oder ausgesetzt wählen.");
        }
        SavingsPlanRun saved;
        try {
            saved = runRepository.saveAndFlush(new SavingsPlanRun(owner, itemKey, date, request.state()));
        } catch (DataIntegrityViolationException | ConcurrencyFailureException e) {
            // Two answers to one term at the same time: the first one counts
            throw new ConflictException("Diese Ausführung ist schon beantwortet.");
        }
        if (request.state() == RunState.DONE) {
            Map<Long, BigDecimal> units = new HashMap<>();
            (request.buys() == null ? List.<BuyRequest>of() : request.buys()).forEach(b -> units.put(b.assetId(), b.units()));
            for (Share share : SavingsPlan.fit(versionAt(items, YearMonth.from(date)).getAmount(), run.shares())) {
                BigDecimal u = units.get(share.assetId());
                if (u == null) {
                    throw new InvalidFieldException("buys", "Bitte für jede Anlage die Stück eintragen.");
                }
                Asset asset = assetRepository.findByIdAndOwner(share.assetId(), owner).orElseThrow();
                long trade = buy(asset.getId(), share.amount(), u, date, depotOf(asset, items, date));
                tradeRepository.findByIdAndOwner(trade, owner).orElseThrow().setSavingsPlanRun(saved);
            }
        }
        return list();
    }

    /** R69: the budget moves the money to the depot account; a buy pays from the depot cash (neutral). */
    private long buy(long assetId, BigDecimal amount, BigDecimal units, LocalDate date, long depot) {
        BigDecimal price = amount.divide(units, SecurityTrade.PRICE_SCALE, RoundingMode.HALF_UP);
        if (!SecurityTrade.priceFits(price)) {
            throw new InvalidFieldException("buys", "Die Stück passen nicht zum Betrag.");
        }
        return tradeService.create(new TradeRequest(assetId, Holdings.TradeKind.BUY, date, units, price, BigDecimal.ZERO,
                depot, depot, null)).id();
    }

    /** R82: the purchases of a one-time investment of today, all or none. */
    @Transactional
    public void buyDistribution(DistributionBuysRequest request) {
        LocalDate today = LocalDate.now(clock);
        checkDepot(request.depotAccountId());
        request.buys().forEach(b -> buy(b.assetId(), b.amount(), b.units(), today, request.depotAccountId()));
    }

    /** F5: opens a skipped run again, whether it was skipped here or its term under "Erwartet" (P7). */
    @Transactional
    public List<PlanResponse> undoSkip(UUID itemKey, LocalDate date) {
        PlannedItem item = items(itemKey).stream()
                .filter(v -> v.schedule() != null && v.schedule().isTerm(date)).findFirst()
                .orElseThrow(() -> new NotFoundException("An diesem Tag ist keine Ausführung."));
        if (runRepository.find(currentUser.get(), itemKey, date)
                .filter(run -> run.getState() == RunState.DONE).isPresent()) {
            throw new ConflictException("Die Käufe sind schon eingetragen.");
        }
        termService.unskip(item.getId(), date);
        return list();
    }

    /** Section 28.4: plan a one-time investment; nothing is booked. */
    @Transactional(readOnly = true)
    public DistributionResponse distribute(DistributionRequest request) {
        User owner = currentUser.get();
        LocalDate today = LocalDate.now(clock);
        Map<Long, Asset> assets = new HashMap<>();
        List<Distribution.Part> parts = new ArrayList<>();
        for (PartRequest p : request.parts()) {
            Asset asset = assetRepository.findByIdAndOwner(p.assetId(), owner)
                    .orElseThrow(() -> new InvalidFieldException("parts", "Die Anlage existiert nicht."));
            assets.put(asset.getId(), asset);
            parts.add(new Distribution.Part(asset.getId(), p.euro(), p.euro() == null ? p.percent() : null));
        }
        Distribution distribution;
        try {
            distribution = Distribution.of(request.amount(), parts);
        } catch (IllegalArgumentException e) {
            throw new InvalidFieldException("parts", "Die Aufteilung ist größer als der Betrag.");
        }
        Positions positions = Positions.load(owner, priceRepository, tradeRepository, transactionRepository,
                assetRepository, quoteRepository);
        List<ShareResponse> amounts = new ArrayList<>();
        for (int i = 0; i < parts.size(); i++) {
            Asset asset = assets.get(parts.get(i).assetId());
            BigDecimal amount = distribution.amounts().get(i);
            amounts.add(new ShareResponse(asset.getId(), asset.getName(), asset.getSri(), amount,
                    SavingsPlan.aboutUnits(amount, dayPrice(positions.of(asset, today)))));
        }
        return new DistributionResponse(amounts, distribution.open());
    }

    private List<PlannedItem> items(UUID itemKey) {
        List<PlannedItem> versions = savingItems(itemKey);
        if (versions.isEmpty()) {
            throw new NotFoundException("Sparplan " + itemKey + " wurde nicht gefunden.");
        }
        return versions;
    }

    /**
     * The versions of the item, locked until the end of the transaction: two changes at once follow each other, so the
     * second one sees the coming state of the first and replaces it.
     */
    private List<PlannedItem> lockedItems(UUID itemKey) {
        try {
            itemRepository.lockVersions(itemKey, currentUser.get());
        } catch (ConcurrencyFailureException e) {
            throw new ConflictException("Der Sparplan wird gerade geändert. Bitte noch einmal versuchen.");
        }
        // Read again: a version added while waiting is not in the locked ones
        return savingItems(itemKey);
    }

    private List<PlannedItem> savingItems(UUID itemKey) {
        return itemRepository.findByItemKeyAndOwner(itemKey, currentUser.get()).stream()
                .filter(PlannedItem::isSaving).toList();
    }

    private static Optional<PlannedItem> covering(List<PlannedItem> versions, YearMonth month) {
        return versions.stream()
                .filter(v -> !v.getValidFrom().isAfter(month) && (v.getValidTo() == null || !v.getValidTo().isBefore(month)))
                .findFirst();
    }

    /** The version of the month, else the next one that starts later, else the last one. */
    private static PlannedItem versionAt(List<PlannedItem> versions, YearMonth month) {
        return covering(versions, month)
                .or(() -> versions.stream().filter(v -> v.getValidFrom().isAfter(month))
                        .min(Comparator.comparing(PlannedItem::getValidFrom)))
                .orElseGet(() -> versions.stream().max(Comparator.comparing(PlannedItem::getValidFrom)).orElseThrow());
    }

    /** The month, or the later one in which the item starts. */
    private static YearMonth firstMonth(List<PlannedItem> versions, YearMonth month) {
        YearMonth start = versionAt(versions, month).getValidFrom();
        return start.isAfter(month) ? start : month;
    }

    /** The terms of all versions of the item from and to inclusive. */
    private static List<LocalDate> terms(List<PlannedItem> versions, LocalDate from, LocalDate to) {
        List<LocalDate> terms = new ArrayList<>();
        for (PlannedItem v : versions) {
            if (v.getRhythmUnit() == null || v.getAnchorDate() == null) {
                continue;
            }
            terms.addAll(new TermSchedule(v.getRhythmUnit(), v.getRhythmCount(), v.getAnchorDate(), v.getValidFrom(),
                    v.getValidTo()).termsBetween(from, to));
        }
        return terms.stream().distinct().sorted().toList();
    }

    /** The terms that can have purchases: not those of a version that goes to a savings account (decision 144). */
    private static List<LocalDate> purchaseTerms(List<PlannedItem> versions, LocalDate from, LocalDate to) {
        return terms(versions, from, to).stream()
                .filter(term -> !versionAt(versions, YearMonth.from(term)).setsAside()).toList();
    }

    private static List<ShareResponse> shares(List<Share> shares, Prices prices) {
        return shares.stream()
                .filter(s -> prices.assets().containsKey(s.assetId()))
                .map(s -> {
                    Asset a = prices.assets().get(s.assetId());
                    return new ShareResponse(a.getId(), a.getName(), a.getSri(), s.amount(),
                            SavingsPlan.aboutUnits(s.amount(), prices.prices().get(a.getId())));
                })
                .toList();
    }

    /**
     * Decision 127, R69, R79: the depot a run buys into, the one of the savings plan at the term. When that is archived
     * the run buys nowhere. A savings plan without one takes the depot of today, else that of the last trade of the asset,
     * else the first of the user, archived ones left out.
     */
    private long depotOf(Asset asset, List<PlannedItem> items, LocalDate term) {
        BankAccount own = versionAt(items, YearMonth.from(term)).planDepot();
        if (own != null) {
            if (own.isArchived()) {
                throw new ConflictException("Das Depot „" + own.getName() + "“ ist archiviert, dort geht kein Kauf mehr.");
            }
            return own.getId();
        }
        BankAccount today = versionAt(items, YearMonth.now(clock)).planDepot();
        if (today != null && !today.isArchived()) {
            return today.getId();
        }
        List<SecurityTrade> trades = tradeRepository.findByAssetOrderByDateAscIdAsc(asset).stream()
                .filter(trade -> !trade.getDepot().isArchived()).toList();
        if (!trades.isEmpty()) {
            return trades.get(trades.size() - 1).getDepot().getId();
        }
        return accountRepository.findAllOrdered(currentUser.get()).stream()
                .filter(a -> a.getRole() == AccountRole.DEPOT && !a.isArchived())
                .findFirst()
                .orElseThrow(() -> new InvalidFieldException("buys", "Bitte zuerst ein Depot anlegen."))
                .getId();
    }

    /** R69: what the depot cash lacks for the buys of an open run. */
    private BigDecimal shortfall(List<Share> shares, List<PlannedItem> items, LocalDate term,
            Map<Long, BigDecimal> cash) {
        Map<Long, BigDecimal> need = new HashMap<>();
        for (Share share : shares) {
            Optional<Asset> asset = assetRepository.findByIdAndOwner(share.assetId(), currentUser.get());
            if (asset.isEmpty()) {
                continue;
            }
            Long depot;
            try {
                depot = depotOf(asset.get(), items, term);
            } catch (InvalidFieldException | ConflictException e) {
                continue;
            }
            need.merge(depot, share.amount(), BigDecimal::add);
        }
        return SavingsPlan.shortfall(need, cash);
    }

    private static BigDecimal dayPrice(Position position) {
        return position.price() != null ? position.price() : position.averagePrice();
    }
}
