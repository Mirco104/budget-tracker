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
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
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

    public record ShareResponse(long assetId, String assetName, int sri, BigDecimal amount, BigDecimal aboutUnits) {
    }

    /**
     * The run of one term (R79). shortfall: what the depot cash lacks for an open run (R69), null when it is enough;
     * transferred: the amount of the booking that moved the money, null without one; inDepot: that money is in a depot
     * of the app.
     */
    public record RunResponse(LocalDate date, RunState state, List<ShareResponse> shares, BigDecimal shortfall,
            BigDecimal transferred, boolean inDepot) {
    }

    /**
     * monthly is the monthly share of the rate (P2), for the forecast (R66); depotAccountId and depotName the depot of
     * the saving item ("in Depot", R69), null without one; nextDate is the next term after today.
     */
    public record PlanResponse(UUID itemKey, String name, long accountId, String accountName, BigDecimal rate,
            BigDecimal monthly, RhythmUnit rhythmUnit, Integer rhythmCount, LocalDate anchorDate,
            List<ShareResponse> split, BigDecimal open, List<RunResponse> runs, Long depotAccountId, String depotName,
            LocalDate nextDate) {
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

    /** A Sparrate that stays on an account (R80); goalName names the saving goal whose Spartopf it fills, else null. */
    public record RateResponse(UUID itemKey, String name, long accountId, String accountName, BigDecimal rate,
            BigDecimal monthly, RhythmUnit rhythmUnit, Integer rhythmCount, LocalDate anchorDate, String goalName) {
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
     * is the month from which it applies, null for the current one. The fields of the saving item are checked by
     * PlannedItemRequest; category, saving goal and the way it is entered stay as they are.
     */
    public record PlanRequest(UUID itemKey, String name, BigDecimal amount, RhythmUnit rhythmUnit, Integer rhythmCount,
            LocalDate anchorDate, Long accountId, Long depotAccountId, YearMonth validFrom,
            @NotNull(message = "Die Aufteilung fehlt.") List<@Valid ShareRequest> shares) {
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
        Map<UUID, List<PlannedItem>> items = itemRepository.findAllOf(owner).stream()
                .filter(PlannedItem::isSaving)
                .collect(Collectors.groupingBy(PlannedItem::getItemKey, LinkedHashMap::new, Collectors.toList()));
        Map<UUID, List<SavingsPlanSplit>> splits = splitRepository.findAllOf(owner).stream()
                .collect(Collectors.groupingBy(SavingsPlanSplit::getItemKey));
        Map<UUID, List<SavingsPlan.Answer>> answers = runRepository.findAllOf(owner).stream()
                .collect(Collectors.groupingBy(SavingsPlanRun::getItemKey,
                        Collectors.mapping(SavingsPlanRun::toAnswer, Collectors.toList())));
        Map<Long, Asset> assets = assetRepository.findByOwnerOrderByNameAsc(owner).stream()
                .collect(Collectors.toMap(Asset::getId, a -> a));
        Positions positions = Positions.load(owner, priceRepository, tradeRepository, transactionRepository,
                assetRepository, quoteRepository);
        Map<Long, BigDecimal> prices = new HashMap<>();
        assets.values().forEach(a -> prices.put(a.getId(), dayPrice(positions.of(a, today))));
        Map<Long, BigDecimal> cash = new HashMap<>();
        accountOverviewService.groups().stream().flatMap(g -> g.accounts().stream())
                .forEach(line -> cash.put(line.id(), line.balance()));

        List<PlanResponse> plans = new ArrayList<>();
        for (Map.Entry<UUID, List<PlannedItem>> entry : items.entrySet()) {
            PlannedItem current = current(entry.getValue(), today);
            if (current.getValidTo() != null && current.getValidTo().isBefore(YearMonth.from(today))) {
                continue;
            }
            List<Version> versions = SavingsPlanSplit.versions(splits.getOrDefault(entry.getKey(), List.of()));
            List<Share> split = SavingsPlan.splitAt(versions, YearMonth.from(today));
            if (!invests(current, split)) {
                continue;
            }
            List<RunResponse> runs = versions.isEmpty() ? List.of()
                    : runs(SavingsPlan.runs(terms(entry.getValue(), versions.get(0).validFrom().atDay(1), today), versions,
                                    answers.getOrDefault(entry.getKey(), List.of()),
                                    termService.skippedDates(entry.getKey())),
                            entry.getKey(), entry.getValue(), assets, prices, cash, today);
            plans.add(new PlanResponse(entry.getKey(), current.getName(), current.getAccount().getId(),
                    current.getAccount().getName(), current.getAmount().abs(), monthly(current), current.getRhythmUnit(),
                    current.getRhythmCount(), current.getAnchorDate(), shares(split, assets, prices),
                    // A rate lowered below the split later leaves nothing open
                    current.getAmount().abs().subtract(sum(split)).max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP),
                    runs,
                    current.getDepotAccount() == null ? null : current.getDepotAccount().getId(),
                    current.getDepotAccount() == null ? null : current.getDepotAccount().getName(),
                    terms(entry.getValue(), today.plusDays(1), today.plusMonths(NEXT_MONTHS)).stream().findFirst().orElse(null)));
        }
        return plans;
    }

    /** R80: a Sparrate is invested when it goes to a depot, lies on one or has a split. */
    private static boolean invests(PlannedItem item, List<Share> split) {
        return item.getDepotAccount() != null || onDepot(item.getAccount()) || !split.isEmpty();
    }

    private static boolean onDepot(BankAccount account) {
        return account.getRole() == AccountRole.DEPOT;
    }

    private List<RunResponse> runs(List<SavingsPlan.Run> all, UUID itemKey, List<PlannedItem> items,
            Map<Long, Asset> assets, Map<Long, BigDecimal> prices, Map<Long, BigDecimal> cash, LocalDate today) {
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
            return new RunResponse(run.date(), run.state(), shares(run.shares(), assets, prices),
                    run.state() == RunState.OPEN ? shortfall(run.shares(), items, cash) : null,
                    term == null ? null : term.bookedAmount().abs(), term != null && term.item().endsInDepot());
        }).toList();
    }

    /** R80, R81: what is saved in the month, invested or set aside, with the Spartöpfe (R51). */
    @Transactional(readOnly = true)
    public FlowResponse flow() {
        User owner = currentUser.get();
        LocalDate today = LocalDate.now(clock);
        YearMonth month = YearMonth.from(today);
        List<PlanResponse> plans = list();
        java.util.Set<UUID> planKeys = plans.stream().map(PlanResponse::itemKey).collect(Collectors.toSet());
        Map<UUID, List<PlannedItem>> items = itemRepository.findAllOf(owner).stream()
                .filter(PlannedItem::isSaving)
                .collect(Collectors.groupingBy(PlannedItem::getItemKey, LinkedHashMap::new, Collectors.toList()));
        List<SavingRateFlow.Item> flowItems = new ArrayList<>();
        List<RateResponse> rateList = new ArrayList<>();
        for (Map.Entry<UUID, List<PlannedItem>> entry : items.entrySet()) {
            // Only the version valid in the month counts (P2)
            entry.getValue().stream()
                    .filter(v -> !v.getValidFrom().isAfter(month) && (v.getValidTo() == null || !v.getValidTo().isBefore(month)))
                    .findFirst()
                    .ifPresent(v -> {
                        boolean plan = planKeys.contains(entry.getKey());
                        flowItems.add(new SavingRateFlow.Item(entry.getKey(), monthly(v), plan,
                                v.getSavingGoal() == null ? null : v.getSavingGoal().getId()));
                        if (!plan) {
                            rateList.add(new RateResponse(entry.getKey(), v.getName(), v.getAccount().getId(),
                                    v.getAccount().getName(), v.getAmount().abs(),
                                    monthly(v).setScale(2, RoundingMode.HALF_UP), v.getRhythmUnit(), v.getRhythmCount(),
                                    v.getAnchorDate(), v.getSavingGoal() == null ? null : v.getSavingGoal().getName()));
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
        List<PlannedItem> versions = savingItems(request.itemKey());
        if (versions.isEmpty()) {
            throw new InvalidFieldException("itemKey", "Die Sparrate existiert nicht.");
        }
        return save(versions, request);
    }

    @Transactional
    public List<PlanResponse> update(UUID itemKey, PlanRequest request) {
        return save(items(itemKey), request);
    }

    private List<PlanResponse> save(List<PlannedItem> versions, PlanRequest request) {
        YearMonth month = YearMonth.now(clock);
        PlannedItem at = versions == null ? null
                : versionAt(versions, request.validFrom() == null ? month : request.validFrom());
        YearMonth from = request.validFrom() != null ? request.validFrom()
                : at != null && at.getValidFrom().isAfter(month) ? at.getValidFrom() : month;
        // R35: in stage 1 the app enters nothing; null takes the default of a saving item
        EntryMode mode = at != null ? at.getEntryMode()
                : currentUser.get().getIstStage() == 1 ? EntryMode.MANUAL : null;
        PlannedItemRequest item = new PlannedItemRequest(request.name(), request.amount(), true,
                at == null || at.getCategory() == null ? null : at.getCategory().getId(), request.accountId(),
                request.rhythmUnit(), request.rhythmCount(), request.anchorDate(), mode,
                at != null && at.isWorkdaysOnly(), from,
                at == null || at.getSavingGoal() == null ? null : at.getSavingGoal().getId(), request.depotAccountId());
        validator.validate(item).stream().findFirst().ifPresent(v -> {
            throw new InvalidFieldException(v.getPropertyPath().toString(), v.getMessage());
        });
        Map<Asset, BigDecimal> split = split(request.shares(), item.amount());
        PlannedItemResponse saved = at == null ? planService.create(item) : planService.update(at.getId(), item);
        if (saved.depotAccountId() == null && !onDepot(accountRepository.findById(saved.accountId()).orElseThrow())) {
            throw new InvalidFieldException("depotAccountId", "Bitte ein Depot wählen.");
        }
        saveSplit(saved.itemKey(), from, split);
        return list();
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

    /** R65: the split from a month on; an empty one ends the split before. */
    private void saveSplit(UUID itemKey, YearMonth from, Map<Asset, BigDecimal> split) {
        User owner = currentUser.get();
        LocalDate start = from.atDay(1);
        for (SavingsPlanSplit s : splitRepository.findOf(owner, itemKey)) {
            if (s.getValidFrom().equals(start)) {
                splitRepository.delete(s);
            } else if (split.isEmpty() && s.getValidFrom().isBefore(start)) {
                s.endBefore(from);
            }
        }
        split.forEach((asset, amount) -> splitRepository.save(new SavingsPlanSplit(owner, itemKey, start, asset, amount)));
    }

    /** R80: "Nur zur Seite legen": from the current month on without depot and split; the item stays in the plan. */
    @Transactional
    public List<PlanResponse> remove(UUID itemKey) {
        YearMonth month = YearMonth.now(clock);
        for (PlannedItem v : items(itemKey)) {
            if (v.getValidTo() != null && v.getValidTo().isBefore(month)) {
                continue;
            }
            if (onDepot(v.getAccount())) {
                throw new ConflictException("Das Konto der Sparrate ist ein Depot.");
            }
            if (v.getDepotAccount() != null) {
                planService.update(v.getId(), new PlannedItemRequest(v.getName(), v.getAmount(), true,
                        v.getCategory() == null ? null : v.getCategory().getId(), v.getAccount().getId(),
                        v.getRhythmUnit(), v.getRhythmCount(), v.getAnchorDate(), v.getEntryMode(), v.isWorkdaysOnly(),
                        v.getValidFrom().isAfter(month) ? v.getValidFrom() : month,
                        v.getSavingGoal() == null ? null : v.getSavingGoal().getId(), null));
            }
        }
        for (SavingsPlanSplit s : splitRepository.findOf(currentUser.get(), itemKey)) {
            if (s.getValidFrom().isBefore(month.atDay(1))) {
                s.endBefore(month);
            } else {
                splitRepository.delete(s);
            }
        }
        return list();
    }

    /** R79: confirm the run of a term with the units of each buy, or skip it. */
    @Transactional
    public List<PlanResponse> run(UUID itemKey, RunRequest request) {
        User owner = currentUser.get();
        LocalDate date = request.date();
        List<PlannedItem> items = items(itemKey);
        List<Version> versions = SavingsPlanSplit.versions(splitRepository.findOf(owner, itemKey));
        List<LocalDate> term = date.isAfter(LocalDate.now(clock)) ? List.of() : terms(items, date, date);
        SavingsPlan.Run run = SavingsPlan.runs(term, versions,
                        runRepository.find(owner, itemKey, date).map(SavingsPlanRun::toAnswer).stream().toList(),
                        termService.skippedDates(itemKey)).stream()
                .findFirst()
                .orElseThrow(() -> new InvalidFieldException("date", "An diesem Tag ist keine Ausführung fällig."));
        if (run.state() != RunState.OPEN) {
            throw new ConflictException(run.state() == RunState.DONE ? "Die Käufe sind schon eingetragen."
                    : "Diese Ausführung ist ausgesetzt.");
        }
        if (request.state() == RunState.OPEN) {
            throw new InvalidFieldException("state", "Bitte ausgeführt oder ausgesetzt wählen.");
        }
        SavingsPlanRun saved = runRepository.save(new SavingsPlanRun(owner, itemKey, date, request.state()));
        if (request.state() == RunState.DONE) {
            Map<Long, BigDecimal> units = new HashMap<>();
            (request.buys() == null ? List.<BuyRequest>of() : request.buys()).forEach(b -> units.put(b.assetId(), b.units()));
            for (Share share : run.shares()) {
                BigDecimal u = units.get(share.assetId());
                if (u == null) {
                    throw new InvalidFieldException("buys", "Bitte für jede Anlage die Stück eintragen.");
                }
                Asset asset = assetRepository.findByIdAndOwner(share.assetId(), owner).orElseThrow();
                long trade = buy(asset.getId(), share.amount(), u, date, depotOf(asset, items));
                tradeRepository.findByIdAndOwner(trade, owner).orElseThrow().setSavingsPlanRun(saved);
            }
        }
        return list();
    }

    /** R69: the budget moves the money to the depot account; a buy pays from the depot cash (neutral). */
    private long buy(long assetId, BigDecimal amount, BigDecimal units, LocalDate date, long depot) {
        return tradeService.create(new TradeRequest(assetId, Holdings.TradeKind.BUY, date, units,
                amount.divide(units, 6, RoundingMode.HALF_UP), BigDecimal.ZERO, depot, depot, null)).id();
    }

    /** R82: the purchases of a one-time investment of today, all or none. */
    @Transactional
    public void buyDistribution(DistributionBuysRequest request) {
        LocalDate today = LocalDate.now(clock);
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

    private List<PlannedItem> savingItems(UUID itemKey) {
        return itemRepository.findByItemKeyAndOwner(itemKey, currentUser.get()).stream()
                .filter(PlannedItem::isSaving).toList();
    }

    private static PlannedItem current(List<PlannedItem> versions, LocalDate today) {
        return versionAt(versions, YearMonth.from(today));
    }

    /** The version of the month, else the latest one. */
    private static PlannedItem versionAt(List<PlannedItem> versions, YearMonth month) {
        return versions.stream()
                .filter(v -> !v.getValidFrom().isAfter(month) && (v.getValidTo() == null || !v.getValidTo().isBefore(month)))
                .findFirst()
                .orElseGet(() -> versions.stream().max(Comparator.comparing(PlannedItem::getValidFrom)).orElseThrow());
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

    private static List<ShareResponse> shares(List<Share> shares, Map<Long, Asset> assets, Map<Long, BigDecimal> prices) {
        return shares.stream()
                .filter(s -> assets.containsKey(s.assetId()))
                .map(s -> {
                    Asset a = assets.get(s.assetId());
                    return new ShareResponse(a.getId(), a.getName(), a.getSri(), s.amount(),
                            SavingsPlan.aboutUnits(s.amount(), prices.get(a.getId())));
                })
                .toList();
    }

    /**
     * Decision 127, R69: the depot a run buys into. The depot of the saving item ("in Depot"), else the plan item's own
     * account when it is a depot, else the depot of the last trade of the asset, else the first depot of the user; an archived
     * depot is left out.
     */
    private long depotOf(Asset asset, List<PlannedItem> items) {
        PlannedItem item = current(items, LocalDate.now(clock));
        if (item.getDepotAccount() != null && !item.getDepotAccount().isArchived()) {
            return item.getDepotAccount().getId();
        }
        if (item.getAccount() != null && !item.getAccount().isArchived() && item.getAccount().getRole() == AccountRole.DEPOT) {
            return item.getAccount().getId();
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
    private BigDecimal shortfall(List<Share> shares, List<PlannedItem> items, Map<Long, BigDecimal> cash) {
        Map<Long, BigDecimal> need = new HashMap<>();
        for (Share share : shares) {
            Optional<Asset> asset = assetRepository.findByIdAndOwner(share.assetId(), currentUser.get());
            if (asset.isEmpty()) {
                continue;
            }
            Long depot;
            try {
                depot = depotOf(asset.get(), items);
            } catch (InvalidFieldException e) {
                continue;
            }
            need.merge(depot, share.amount(), BigDecimal::add);
        }
        return SavingsPlan.shortfall(need, cash);
    }

    private static BigDecimal dayPrice(Position position) {
        return position.price() != null ? position.price() : position.averagePrice();
    }

    private static BigDecimal sum(List<Share> shares) {
        return shares.stream().map(Share::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
    }
}
