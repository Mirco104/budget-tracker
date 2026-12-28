package io.github.mirco104.budget.wealth;

import io.github.mirco104.budget.bankaccount.AccountBalance;
import io.github.mirco104.budget.bankaccount.AccountOverviewService;
import io.github.mirco104.budget.bankaccount.AccountOverviewService.AccountHistory;
import io.github.mirco104.budget.common.InvalidFieldException;
import io.github.mirco104.budget.transaction.Transaction;
import io.github.mirco104.budget.transaction.TransactionRepository;
import io.github.mirco104.budget.user.CurrentUser;
import io.github.mirco104.budget.user.User;
import io.github.mirco104.budget.user.UserRepository;
import io.github.mirco104.budget.user.WealthLevel;
import io.github.mirco104.budget.wealth.WealthItemService.ItemResponse;
import io.github.mirco104.budget.wealth.WealthService.WealthResponse;
import io.github.mirco104.budget.wealth.quote.QuoteRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/** The selection of the wealth with its allocation (R64), its history and the return of a period (R62, R63). */
@Service
public class WealthAnalysisService {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Map<AssetClass, String> CLASS_LABELS = Map.of(AssetClass.ETF, "ETF", AssetClass.STOCK, "Aktie",
            AssetClass.FUND, "Fonds", AssetClass.BOND, "Anleihe", AssetClass.CRYPTO, "Krypto",
            AssetClass.COMMODITY, "Rohstoff");
    private static final Map<WealthItemClass, String> ITEM_LABELS = Map.of(WealthItemClass.PROPERTY, "Immobilie",
            WealthItemClass.VEHICLE, "Fahrzeug", WealthItemClass.OTHER, "Sonstiges", WealthItemClass.LOAN, "Kredit");

    private final WealthService wealthService;
    private final AccountOverviewService accountOverviewService;
    private final AssetRepository assetRepository;
    private final AssetPriceRepository priceRepository;
    private final SecurityTradeRepository tradeRepository;
    private final TransactionRepository transactionRepository;
    private final QuoteRepository quoteRepository;
    private final WealthValueRepository valueRepository;
    private final UserRepository userRepository;
    private final CurrentUser currentUser;
    private final Clock clock;
    private final DepotTotals depotTotals;

    public WealthAnalysisService(WealthService wealthService, AccountOverviewService accountOverviewService,
            AssetRepository assetRepository, AssetPriceRepository priceRepository,
            SecurityTradeRepository tradeRepository, TransactionRepository transactionRepository,
            QuoteRepository quoteRepository, WealthValueRepository valueRepository, UserRepository userRepository,
            CurrentUser currentUser, Clock clock, DepotTotals depotTotals) {
        this.depotTotals = depotTotals;
        this.wealthService = wealthService;
        this.accountOverviewService = accountOverviewService;
        this.assetRepository = assetRepository;
        this.priceRepository = priceRepository;
        this.tradeRepository = tradeRepository;
        this.transactionRepository = transactionRepository;
        this.quoteRepository = quoteRepository;
        this.valueRepository = valueRepository;
        this.userRepository = userRepository;
        this.currentUser = currentUser;
        this.clock = clock;
    }

    /**
     * R64: the groups with their items; excluded are the unselected keys, hasDebts tells whether debts exist,
     * notIncluded are the selected accounts below zero (decision 133), withoutValue is what is worth nothing today but
     * counts in the history (R86), selected or not.
     */
    public record AllocationResponse(AllocationBy by, BigDecimal total, List<Allocation.Group> groups,
            List<Allocation.NotIncluded> notIncluded, List<WithoutValue> withoutValue, List<String> excluded,
            boolean hasDebts) {
    }

    /** R86: an account with 0 € or less, or an asset without holding. */
    public record WithoutValue(String key, String label) {
    }

    public record SelectionRequest(List<String> excluded) {
    }

    /** R62, R63: the points of the selection and performance, return and return per year of its assets. */
    public record HistoryResponse(HistoryPeriod period, boolean subtractDebts, List<WealthHistory.Point> points,
            BigDecimal performance, BigDecimal returnRate, BigDecimal perYear) {
    }

    @Transactional(readOnly = true)
    public AllocationResponse allocation(AllocationBy by) {
        WealthResponse wealth = wealthService.today();
        Set<String> excluded = excluded(wealth);
        List<Allocation.Item> items = items(wealth, by);
        // A depot as one value has its account as key, like the cash it includes (R83)
        List<Allocation.Item> accounts = java.util.stream.Stream.concat(wealth.accountList().stream()
                        .map(a -> new Allocation.Item("K:" + a.id(), a.name(), "K", "Konten", a.balance())),
                wealth.depotList().stream().filter(WealthService.Depot::whole)
                        .map(d -> new Allocation.Item("K:" + d.accountId(), d.name(), "K", "Konten", d.value()))).toList();
        BigDecimal total = items.stream().filter(i -> !excluded.contains(i.key())).map(Allocation.Item::value)
                .reduce(BigDecimal.ZERO, BigDecimal::add).setScale(2, java.math.RoundingMode.HALF_UP);
        return new AllocationResponse(by, total, Allocation.of(items, excluded),
                Allocation.notIncluded(accounts, excluded), withoutValue(wealth), List.copyOf(excluded),
                !wealth.debtList().isEmpty());
    }

    /** R64: the selection is saved per user and holds for history and allocation. */
    @Transactional
    public AllocationResponse select(SelectionRequest request, AllocationBy by) {
        List<String> keys = request.excluded() == null ? List.of() : request.excluded();
        if (keys.size() > 200 || keys.stream().anyMatch(k -> k == null || !k.matches("[AKR]:\\d{1,18}"))) {
            throw new InvalidFieldException("excluded", "Die Auswahl ist ungültig.");
        }
        User user = userRepository.findById(currentUser.get().getId()).orElseThrow();
        user.setAllocationExcluded(JSON.writeValueAsString(new LinkedHashSet<>(keys)));
        return allocation(by);
    }

    @Transactional(readOnly = true)
    public HistoryResponse history(HistoryPeriod period, boolean subtractDebts) {
        User owner = currentUser.get();
        LocalDate today = LocalDate.now(clock);
        WealthResponse wealth = wealthService.today();
        Set<String> excluded = excluded(wealth);
        // R86: nothing selected is no history, and debts do not count then
        if (java.util.stream.Stream.concat(items(wealth, AllocationBy.ASSET).stream().map(Allocation.Item::key),
                withoutValue(wealth).stream().map(WithoutValue::key)).allMatch(excluded::contains)) {
            return new HistoryResponse(period, subtractDebts, List.of(), BigDecimal.ZERO.setScale(2), null, null);
        }
        Positions positions = Positions.load(owner, priceRepository, tradeRepository, transactionRepository,
                assetRepository, quoteRepository);

        // R83: with TOTAL a depot is selected as a whole, by its account
        boolean wholeDepots = owner.getWealthLevel() == WealthLevel.TOTAL;
        List<Asset> all = assetRepository.findByOwnerOrderByNameAsc(owner);
        List<Asset> assets = all.stream().filter(a -> !excluded.contains("A:" + a.getId())).toList();
        Map<Long, DepotTotals.Depot> totals = depotTotals.load(owner);
        Set<Long> depotIds = new java.util.TreeSet<>(positions.tradeDepots());
        depotIds.addAll(totals.keySet());
        List<WealthHistory.Series> series = new ArrayList<>();
        Map<Long, DepotSeries> byTotals = new HashMap<>();
        for (long depotId : depotIds) {
            boolean account = !excluded.contains("K:" + depotId);
            List<Asset> selected = !wholeDepots ? assets : account ? all : List.of();
            if (totals.containsKey(depotId)) {
                byTotals.put(depotId, totals.get(depotId).series(owner.getWealthLevel(), positions, selected, account));
            } else {
                series.addAll(positions.series(depotId, selected));
            }
        }
        series.addAll(byTotals.values());
        List<AccountHistory> accounts = accountOverviewService.histories().stream()
                .filter(a -> !excluded.contains("K:" + a.id()) && !totals.containsKey(a.id()))
                .toList();
        Map<Long, List<NetWorth.Value>> values = valueRepository.findAllOf(owner).stream()
                .collect(Collectors.groupingBy(v -> v.getItem().getId(),
                        Collectors.mapping(WealthValue::toValue, Collectors.toList())));
        List<List<NetWorth.Value>> realAssets = wealth.realAssetList().stream()
                .filter(r -> !excluded.contains("R:" + r.id()))
                .map(r -> values.getOrDefault(r.id(), List.of()))
                .toList();
        // A debt that belongs to an unselected real asset is left out with it
        List<List<NetWorth.Value>> debts = wealth.debtList().stream()
                .filter(d -> d.linkedItemId() == null || !excluded.contains("R:" + d.linkedItemId()))
                .map(d -> values.getOrDefault(d.id(), List.of()))
                .toList();

        LocalDate first = firstEntry(series, accounts, realAssets, subtractDebts ? debts : List.of());
        LocalDate from = period.from(today, first);
        List<LocalDate> days = WealthHistory.days(from, today);
        Map<LocalDate, BigDecimal> cash = new HashMap<>();
        for (LocalDate day : days) {
            BigDecimal sum = BigDecimal.ZERO;
            for (AccountHistory account : accounts) {
                sum = sum.add(AccountBalance.balanceOn(account.statements(), account.entries(), day));
            }
            cash.put(day, sum);
        }
        List<WealthHistory.Point> points = WealthHistory.points(days, series, realAssets, debts, cash, subtractDebts);

        List<PeriodReturn.Flow> income = transactionRepository.findAssetIncomeBetween(owner, from.plusDays(1), today).stream()
                .filter(t -> incomeCounts(t, excluded, wholeDepots, positions, byTotals))
                .map(t -> new PeriodReturn.Flow(t.getDate(), t.getAmount().negate()))
                .toList();
        PeriodReturn returns = selectionReturn(income, series, points, from, today);
        return new HistoryResponse(period, subtractDebts, points, returns.performance(), returns.returnRate(),
                returns.perYear());
    }

    /**
     * R62 (decision 129): the return of the whole selection, like the line: value at the start and the end of the
     * history; buys of the selected assets are paid in and sales and paid income taken out at their day; what accounts,
     * real assets and debts paid in counts at the month end (WealthHistory.otherFlows).
     */
    private static PeriodReturn selectionReturn(List<PeriodReturn.Flow> income, List<? extends WealthHistory.Series> series,
            List<WealthHistory.Point> points, LocalDate from, LocalDate to) {
        BigDecimal start = points.isEmpty() ? BigDecimal.ZERO : points.get(0).value();
        BigDecimal end = points.isEmpty() ? BigDecimal.ZERO : points.get(points.size() - 1).value();
        List<PeriodReturn.Flow> flows = new ArrayList<>(WealthHistory.otherFlows(points, series));
        series.forEach(s -> s.payments().stream()
                .filter(f -> f.date().isAfter(from) && !f.date().isAfter(to)).forEach(flows::add));
        flows.addAll(income);
        return PeriodReturn.of(start, end, flows, from, to);
    }

    private static LocalDate firstEntry(List<WealthHistory.Series> series, List<AccountHistory> accounts,
            List<List<NetWorth.Value>> realAssets, List<List<NetWorth.Value>> debts) {
        List<LocalDate> dates = new ArrayList<>();
        series.forEach(s -> s.payments().forEach(f -> dates.add(f.date())));
        accounts.forEach(a -> {
            a.entries().forEach(e -> dates.add(e.date()));
            a.statements().forEach(s -> dates.add(s.date()));
        });
        realAssets.forEach(v -> v.forEach(x -> dates.add(x.date())));
        debts.forEach(v -> v.forEach(x -> dates.add(x.date())));
        return dates.stream().min(LocalDate::compareTo).orElse(null);
    }

    /** F4: without a saved selection everything but the real assets is selected. */
    private Set<String> excluded(WealthResponse wealth) {
        User user = userRepository.findById(currentUser.get().getId()).orElseThrow();
        if (user.getAllocationExcluded() == null) {
            return wealth.realAssetList().stream().map(r -> "R:" + r.id()).collect(Collectors.toCollection(LinkedHashSet::new));
        }
        return new LinkedHashSet<>(JSON.readValue(user.getAllocationExcluded(), new TypeReference<List<String>>() { }));
    }

    /**
     * R62: whether income of an asset is performance of the selection. While the total value of a depot counts (R76), income
     * on its account is part of the value already.
     */
    private static boolean incomeCounts(Transaction income, Set<String> excluded, boolean wholeDepots, Positions positions,
            Map<Long, DepotSeries> byTotals) {
        long account = income.getAccount().getId();
        long asset = income.getAsset().getId();
        DepotSeries depot = byTotals.get(account);
        if (depot != null && depot.totalCounts(income.getDate().minusDays(1))) {
            return false;
        }
        if (!wholeDepots) {
            return !excluded.contains("A:" + asset);
        }
        List<Long> depots = positions.depotsOf(asset);
        long owner = depots.contains(account) || depots.isEmpty() ? account : depots.get(0);
        return !excluded.contains("K:" + owner);
    }

    /** R86: what counts in the history but is worth nothing today, so it can be unselected too; by name. */
    private List<WithoutValue> withoutValue(WealthResponse wealth) {
        User owner = currentUser.get();
        Set<String> shown = items(wealth, AllocationBy.ASSET).stream().map(Allocation.Item::key).collect(Collectors.toSet());
        Map<String, String> found = new java.util.LinkedHashMap<>();
        wealth.accountList().forEach(a -> found.put("K:" + a.id(), a.name()));
        wealth.depotList().stream().filter(WealthService.Depot::whole).forEach(d -> found.put("K:" + d.accountId(), d.name()));
        depotTotals.load(owner).values().forEach(d -> found.put("K:" + d.accountId(), d.name()));
        if (owner.getWealthLevel() != WealthLevel.TOTAL) {
            Positions positions = Positions.load(owner, priceRepository, tradeRepository, transactionRepository,
                    assetRepository, quoteRepository);
            assetRepository.findByOwnerOrderByNameAsc(owner).stream().filter(a -> positions.counts(a.getId()))
                    .forEach(a -> found.put("A:" + a.getId(), a.getName()));
        }
        return found.entrySet().stream().filter(e -> !shown.contains(e.getKey()))
                .map(e -> new WithoutValue(e.getKey(), e.getValue()))
                .sorted(java.util.Comparator.comparing(w -> w.label().toLowerCase(java.util.Locale.ROOT)))
                .toList();
    }

    private static List<Allocation.Item> items(WealthResponse wealth, AllocationBy by) {
        List<Allocation.Item> items = new ArrayList<>();
        for (WealthService.Depot depot : wealth.depotList()) {
            if (depot.whole() && depot.value().signum() > 0) {
                String account = "K:" + depot.accountId();
                items.add(switch (by) {
                    // Its assets are not known here, so neither are class and risk (R83)
                    case CLASS, RISK -> new Allocation.Item(account, depot.name(), "T", "Depots", depot.value());
                    case ASSET -> new Allocation.Item(account, depot.name(), account, depot.name(), depot.value());
                    case PLACE -> new Allocation.Item(account, depot.name(), "D:" + depot.accountId(), depot.name(), depot.value());
                });
            }
            for (WealthService.DepotPosition dp : depot.positions()) {
                Position p = dp.position();
                String key = "A:" + p.id();
                switch (by) {
                    case CLASS -> items.add(new Allocation.Item(key, p.name(), "C:" + p.assetClass(),
                            CLASS_LABELS.get(p.assetClass()), p.value()));
                    case ASSET -> items.add(new Allocation.Item(key, p.name(), key, p.name(), p.value()));
                    // Decision 141: an asset without a risk class has its own group
                    case RISK -> items.add(p.sri() == null
                            ? new Allocation.Item(key, p.name(), "N", "Ohne Risikoklasse", p.value())
                            : new Allocation.Item(key, p.name(), "S:" + p.sri(), "SRI " + p.sri(), p.value()));
                    case PLACE -> items.add(new Allocation.Item(key, p.name(), "D:" + depot.accountId(), depot.name(),
                            p.value()));
                }
            }
        }
        for (WealthService.AccountItem a : wealth.accountList()) {
            // Below zero it is no slice but in notIncluded (decision 133)
            if (a.balance().signum() <= 0) {
                continue;
            }
            String key = "K:" + a.id();
            // As in the mockup: an account is risk class 1 and its own place
            items.add(switch (by) {
                case ASSET, PLACE -> new Allocation.Item(key, a.name(), key, a.name(), a.balance());
                case RISK -> new Allocation.Item(key, a.name(), "S:1", "SRI 1", a.balance());
                case CLASS -> new Allocation.Item(key, a.name(), "K", "Konten", a.balance());
            });
        }
        for (ItemResponse r : wealth.realAssetList()) {
            String key = "R:" + r.id();
            items.add(switch (by) {
                case CLASS -> new Allocation.Item(key, r.name(), "I:" + r.itemClass(), ITEM_LABELS.get(r.itemClass()), r.value());
                case ASSET -> new Allocation.Item(key, r.name(), key, r.name(), r.value());
                case RISK, PLACE -> new Allocation.Item(key, r.name(), "R", "Sachwerte", r.value());
            });
        }
        // Decision 127: an asset in two depots is one item per group
        Map<String, Allocation.Item> merged = new java.util.LinkedHashMap<>();
        for (Allocation.Item item : items) {
            merged.merge(item.key() + "|" + item.groupKey(), item, (x, y) -> new Allocation.Item(x.key(), x.label(),
                    x.groupKey(), x.groupLabel(), x.value().add(y.value())));
        }
        return new ArrayList<>(merged.values());
    }
}
