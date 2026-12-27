package io.github.mirco104.budget.wealth;

import io.github.mirco104.budget.common.ConflictException;
import io.github.mirco104.budget.common.InvalidFieldException;
import io.github.mirco104.budget.common.NotFoundException;
import io.github.mirco104.budget.plan.PlannedItem;
import io.github.mirco104.budget.plan.PlannedItemRepository;
import io.github.mirco104.budget.plan.TermSchedule;
import io.github.mirco104.budget.transaction.TransactionRepository;
import io.github.mirco104.budget.user.CurrentUser;
import io.github.mirco104.budget.user.User;
import io.github.mirco104.budget.wealth.SavingsPlan.RunState;
import io.github.mirco104.budget.wealth.SavingsPlan.Share;
import io.github.mirco104.budget.wealth.SavingsPlan.Version;
import io.github.mirco104.budget.wealth.TradeService.TradeRequest;
import io.github.mirco104.budget.wealth.quote.QuoteRepository;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Digits;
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
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** R65: savings plans with their split, the runs to confirm (F5) and the one-time investment. */
@Service
public class SavingsPlanService {

    /** How many runs back the page shows. */
    private static final int RUNS_SHOWN = 12;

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
    private final io.github.mirco104.budget.plan.TermService termService;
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
            io.github.mirco104.budget.plan.TermService termService, CurrentUser currentUser, Clock clock) {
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

    /** shortfall: what the depot cash lacks for an open run (R69), null when it is enough. */
    public record RunResponse(YearMonth month, LocalDate date, RunState state, List<ShareResponse> shares,
            BigDecimal shortfall) {
    }

    /**
     * monthly is the monthly share of the rate (P2), for the forecast (R66); depotAccountId and depotName the depot of
     * the saving item ("in Depot", R69), null without one.
     */
    public record PlanResponse(UUID itemKey, String name, String accountName, BigDecimal rate, BigDecimal monthly,
            YearMonth splitFrom, List<ShareResponse> split, BigDecimal open, List<RunResponse> runs,
            Long depotAccountId, String depotName) {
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

    /** R65, R69: where the Sparrate of the month flows (SavingRateFlow), with the savings plans and the Spartöpfe. */
    public record FlowResponse(BigDecimal rate, BigDecimal plans, BigDecimal pots, BigDecimal free,
            List<FlowPlan> planList, List<PotResponse> potList) {
    }

    public record ShareRequest(@NotNull(message = "Bitte eine Anlage wählen.") Long assetId,
            @NotNull(message = "Bitte einen Betrag eintragen.")
            @Positive(message = "Der Betrag muss größer als 0 sein.")
            @Digits(integer = 17, fraction = 2, message = "Der Betrag hat höchstens 2 Nachkommastellen.")
            BigDecimal amount) {
    }

    public record SplitRequest(@NotNull(message = "„Gilt ab“ ist Pflicht.") YearMonth validFrom,
            @NotNull List<@Valid ShareRequest> shares) {
    }

    public record BuyRequest(@NotNull(message = "Bitte eine Anlage wählen.") Long assetId,
            @NotNull(message = "Bitte die Stück eintragen.")
            @Positive(message = "Die Stückzahl muss größer als 0 sein.")
            @Digits(integer = 11, fraction = 8, message = "Die Stückzahl hat höchstens 8 Nachkommastellen.")
            BigDecimal units) {
    }

    public record RunRequest(@NotNull(message = "Bitte einen Monat wählen.") YearMonth month,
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

    @Transactional(readOnly = true)
    public List<PlanResponse> list() {
        User owner = currentUser.get();
        LocalDate today = LocalDate.now(clock);
        Map<UUID, List<PlannedItem>> items = itemRepository.findAllOf(owner).stream()
                .filter(PlannedItem::isSaving)
                .collect(Collectors.groupingBy(PlannedItem::getItemKey, LinkedHashMap::new, Collectors.toList()));
        Map<UUID, List<SavingsPlanSplit>> splits = splitRepository.findAllOf(owner).stream()
                .collect(Collectors.groupingBy(SavingsPlanSplit::getItemKey));
        Map<UUID, Map<YearMonth, RunState>> runs = new HashMap<>();
        runRepository.findAllOf(owner).forEach(r -> runs.computeIfAbsent(r.getItemKey(), k -> new HashMap<>())
                .put(YearMonth.from(r.getMonth()), r.getState()));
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
            // R69: a saving item is a savings plan when it goes to a depot or has a split
            if (current.getDepotAccount() == null && !splits.containsKey(entry.getKey())) {
                continue;
            }
            List<Version> versions = versions(splits.getOrDefault(entry.getKey(), List.of()));
            List<Share> split = SavingsPlan.splitAt(versions, YearMonth.from(today));
            YearMonth splitFrom = versions.stream().map(Version::validFrom).filter(m -> !m.isAfter(YearMonth.from(today)))
                    .max(Comparator.naturalOrder()).orElse(null);
            List<RunResponse> runList = versions.isEmpty() ? List.of()
                    : SavingsPlan.runs(terms(entry.getValue(), versions.get(0).validFrom().atDay(1), today), versions,
                                    runs.getOrDefault(entry.getKey(), Map.of()),
                                    termService.skippedDates(entry.getKey())).stream()
                            .limit(RUNS_SHOWN)
                            .map(r -> new RunResponse(r.month(), r.date(), r.state(), shares(r.shares(), assets, prices),
                                    r.state() == RunState.OPEN ? shortfall(r.shares(), entry.getValue(), cash) : null))
                            .toList();
            BigDecimal monthly = monthly(current);
            plans.add(new PlanResponse(entry.getKey(), current.getName(), current.getAccount().getName(),
                    current.getAmount().abs(), monthly, splitFrom, shares(split, assets, prices),
                    // A rate lowered below the split later leaves nothing open
                    current.getAmount().abs().subtract(sum(split)).max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP),
                    runList,
                    current.getDepotAccount() == null ? null : current.getDepotAccount().getId(),
                    current.getDepotAccount() == null ? null : current.getDepotAccount().getName()));
        }
        return plans;
    }

    /** R65, R69: the flow of the Sparrate of the month into savings plans, Spartöpfe (R51) and what is free. */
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
        for (Map.Entry<UUID, List<PlannedItem>> entry : items.entrySet()) {
            // Only the version valid in the month counts (P2)
            entry.getValue().stream()
                    .filter(v -> !v.getValidFrom().isAfter(month) && (v.getValidTo() == null || !v.getValidTo().isBefore(month)))
                    .findFirst()
                    .ifPresent(v -> flowItems.add(new SavingRateFlow.Item(entry.getKey(), monthly(v),
                            planKeys.contains(entry.getKey()), v.getSavingGoal() == null ? null : v.getSavingGoal().getId())));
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
        return new FlowResponse(flow.rate(), flow.plans(), flow.pots(), flow.free(), planList, potList);
    }

    private static BigDecimal monthly(PlannedItem item) {
        return item.getRhythmUnit() == null ? item.getAmount().abs()
                : io.github.mirco104.budget.plan.PlanCalculator.monthlyShare(item.getAmount().abs(),
                        item.getRhythmUnit(), item.getRhythmCount());
    }

    /** R65: the split from a month; an empty list ends the split from then on. */
    @Transactional
    public List<PlanResponse> split(UUID itemKey, SplitRequest request) {
        User owner = currentUser.get();
        List<PlannedItem> versions = items(itemKey);
        PlannedItem at = versions.stream()
                .filter(v -> !v.getValidFrom().isAfter(request.validFrom())
                        && (v.getValidTo() == null || !v.getValidTo().isBefore(request.validFrom())))
                .findFirst().orElse(current(versions, LocalDate.now(clock)));
        List<Share> shares = new ArrayList<>();
        Map<Long, Asset> assets = new HashMap<>();
        for (ShareRequest s : request.shares()) {
            Asset asset = assetRepository.findByIdAndOwner(s.assetId(), owner)
                    .orElseThrow(() -> new InvalidFieldException("shares", "Die Anlage existiert nicht."));
            if (assets.put(asset.getId(), asset) != null) {
                throw new InvalidFieldException("shares", "Jede Anlage nur einmal.");
            }
            shares.add(new Share(asset.getId(), s.amount().setScale(2, RoundingMode.HALF_UP)));
        }
        try {
            SavingsPlan.open(at.getAmount(), shares);
        } catch (IllegalArgumentException e) {
            throw new InvalidFieldException("shares", "Die Aufteilung ist größer als die Rate.");
        }
        LocalDate from = request.validFrom().atDay(1);
        splitRepository.deleteVersion(owner, itemKey, from);
        splitRepository.flush();
        if (shares.isEmpty()) {
            // An empty split from a month: one marker would be needed; without shares the plan simply keeps none
            return list();
        }
        for (Share s : shares) {
            splitRepository.save(new SavingsPlanSplit(owner, itemKey, from, assets.get(s.assetId()), s.amount()));
        }
        return list();
    }

    /** F5: confirm a run with the units of each buy, or skip it. */
    @Transactional
    public List<PlanResponse> run(UUID itemKey, RunRequest request) {
        User owner = currentUser.get();
        LocalDate today = LocalDate.now(clock);
        List<PlannedItem> items = items(itemKey);
        List<Version> versions = versions(splitRepository.findAllOf(owner).stream()
                .filter(s -> s.getItemKey().equals(itemKey)).toList());
        SavingsPlan.Run run = versions.isEmpty() ? null
                : SavingsPlan.runs(terms(items, versions.get(0).validFrom().atDay(1), today), versions, Map.of(),
                                termService.skippedDates(itemKey)).stream()
                        .filter(r -> r.month().equals(request.month()))
                        // Provisional (decision 132): one run for the month, so a skipped term does not end the others
                        .min(Comparator.comparing(r -> r.state() == RunState.SKIPPED)).orElse(null);
        if (run == null) {
            throw new InvalidFieldException("month", "In diesem Monat ist keine Ausführung fällig.");
        }
        if (runRepository.find(owner, itemKey, request.month().atDay(1)).isPresent()) {
            throw new ConflictException("Dieser Monat ist schon erledigt.");
        }
        if (run.state() == RunState.SKIPPED) {
            throw new ConflictException("Dieser Monat ist ausgesetzt.");
        }
        if (request.state() == RunState.DONE) {
            Map<Long, BigDecimal> units = new HashMap<>();
            (request.buys() == null ? List.<BuyRequest>of() : request.buys()).forEach(b -> units.put(b.assetId(), b.units()));
            for (Share share : run.shares()) {
                BigDecimal u = units.get(share.assetId());
                if (u == null) {
                    throw new InvalidFieldException("buys", "Bitte für jede Anlage die Stück eintragen.");
                }
                Asset asset = assetRepository.findByIdAndOwner(share.assetId(), owner).orElseThrow();
                BigDecimal price = share.amount().divide(u, 6, RoundingMode.HALF_UP);
                // R69: the budget moves the money to the depot account; the buys pay from the depot cash (neutral)
                long depot = depotOf(asset, items);
                tradeService.create(new TradeRequest(asset.getId(), Holdings.TradeKind.BUY, run.date().isAfter(today) ? today : run.date(),
                        u, price, BigDecimal.ZERO, depot, depot, null));
            }
        } else if (request.state() != RunState.SKIPPED) {
            throw new InvalidFieldException("state", "Bitte ausgeführt oder ausgesetzt wählen.");
        }
        runRepository.save(new SavingsPlanRun(owner, itemKey, request.month().atDay(1), request.state()));
        return list();
    }

    /** F5: opens a skipped run again, whether it was skipped here or its term under "Erwartet" (P7). */
    @Transactional
    public List<PlanResponse> undoSkip(UUID itemKey, LocalDate date) {
        PlannedItem item = items(itemKey).stream()
                .filter(v -> v.schedule() != null && v.schedule().isTerm(date)).findFirst()
                .orElseThrow(() -> new NotFoundException("An diesem Tag ist keine Ausführung."));
        if (runRepository.find(currentUser.get(), itemKey, date.withDayOfMonth(1))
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
        List<PlannedItem> versions = itemRepository.findByItemKeyAndOwner(itemKey, currentUser.get()).stream()
                .filter(PlannedItem::isSaving).toList();
        if (versions.isEmpty()) {
            throw new NotFoundException("Sparplan " + itemKey + " wurde nicht gefunden.");
        }
        return versions;
    }

    private static PlannedItem current(List<PlannedItem> versions, LocalDate today) {
        YearMonth month = YearMonth.from(today);
        Optional<PlannedItem> now = versions.stream()
                .filter(v -> !v.getValidFrom().isAfter(month) && (v.getValidTo() == null || !v.getValidTo().isBefore(month)))
                .findFirst();
        return now.orElseGet(() -> versions.stream().max(Comparator.comparing(PlannedItem::getValidFrom)).orElseThrow());
    }

    /** The terms of all versions of the item from the day to today. */
    private static List<LocalDate> terms(List<PlannedItem> versions, LocalDate from, LocalDate today) {
        List<LocalDate> terms = new ArrayList<>();
        for (PlannedItem v : versions) {
            if (v.getRhythmUnit() == null || v.getAnchorDate() == null) {
                continue;
            }
            terms.addAll(new TermSchedule(v.getRhythmUnit(), v.getRhythmCount(), v.getAnchorDate(), v.getValidFrom(),
                    v.getValidTo()).termsBetween(from, today));
        }
        return terms.stream().distinct().sorted().toList();
    }

    private static List<Version> versions(List<SavingsPlanSplit> splits) {
        Map<LocalDate, List<Share>> byFrom = new java.util.TreeMap<>();
        splits.forEach(s -> byFrom.computeIfAbsent(s.getValidFrom(), k -> new ArrayList<>())
                .add(new Share(s.getAsset().getId(), s.getAmount())));
        return byFrom.entrySet().stream().map(e -> new Version(YearMonth.from(e.getKey()), e.getValue())).toList();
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
        if (item.getAccount() != null && !item.getAccount().isArchived() && item.getAccount().getRole() == io.github.mirco104.budget.bankaccount.AccountRole.DEPOT) {
            return item.getAccount().getId();
        }
        List<SecurityTrade> trades = tradeRepository.findByAssetOrderByDateAscIdAsc(asset).stream()
                .filter(trade -> !trade.getDepot().isArchived()).toList();
        if (!trades.isEmpty()) {
            return trades.get(trades.size() - 1).getDepot().getId();
        }
        return accountRepository.findAllOrdered(currentUser.get()).stream()
                .filter(a -> a.getRole() == io.github.mirco104.budget.bankaccount.AccountRole.DEPOT && !a.isArchived())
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
