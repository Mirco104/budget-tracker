package io.github.mirco104.budget.wealth;

import io.github.mirco104.budget.bankaccount.AccountBalance;
import io.github.mirco104.budget.bankaccount.AccountOverviewService;
import io.github.mirco104.budget.bankaccount.AccountOverviewService.AccountHistory;
import io.github.mirco104.budget.bankaccount.AccountRole;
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
import java.util.Comparator;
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
            AssetClass.COMMODITY, "Rohstoff", AssetClass.PRIVATE_EQUITY, "Private Equity",
            AssetClass.OTHER, "Sonstige Anlage");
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
     * notIncluded are the selected accounts below zero (decision 133), sold are the assets without units that still
     * count in the history (R86), selected or not.
     */
    public record AllocationResponse(AllocationBy by, BigDecimal total, List<Allocation.Group> groups,
            List<Allocation.NotIncluded> notIncluded, List<Sold> sold, List<String> excluded,
            boolean hasDebts) {
    }

    /** R86: an asset without units; date is the day the last ones were sold, null if it never had any. */
    public record Sold(String key, String label, LocalDate date) {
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
                        .map(a -> new Allocation.Item("K:" + a.id(), accountLabel(a), "K", "Konten", a.balance())),
                wealth.depotList().stream().filter(WealthService.Depot::whole)
                        .map(d -> new Allocation.Item("K:" + d.accountId(), d.name(), "K", "Konten", d.value()))).toList();
        return new AllocationResponse(by, Allocation.total(items, excluded), Allocation.of(items, excluded),
                Allocation.notIncluded(accounts, excluded), sold(wealth), List.copyOf(excluded),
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
                sold(wealth).stream().map(Sold::key)).allMatch(excluded::contains)) {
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
        // R110: without a balance an account counts neither today nor in the past
        Set<Long> withoutBalance = wealth.accountsWithoutBalance().stream().map(WealthService.AccountRef::id)
                .collect(Collectors.toSet());
        List<AccountHistory> accounts = accountOverviewService.histories().stream()
                .filter(a -> !excluded.contains("K:" + a.id()) && !totals.containsKey(a.id())
                        && !withoutBalance.contains(a.id()))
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
                sum = sum.add(AccountBalance.inHistory(account.statements(), account.entries(), day));
            }
            cash.put(day, sum);
        }
        List<WealthHistory.Point> points = WealthHistory.points(days, series, realAssets, debts, cash, subtractDebts);

        // R62: from the first entry on everything counts, also what happened on that day
        boolean fromFirst = from.equals(first);
        List<PeriodReturn.Flow> income = transactionRepository
                .findAssetIncomeBetween(owner, fromFirst ? from : from.plusDays(1), today).stream()
                .filter(t -> incomeCounts(t, excluded, wholeDepots, positions, byTotals))
                .map(t -> new PeriodReturn.Flow(t.getDate(), t.getAmount().negate()))
                .toList();
        PeriodReturn returns = selectionReturn(income, series, points, from, today, fromFirst);
        return new HistoryResponse(period, subtractDebts, points, returns.performance(), returns.returnRate(),
                returns.perYear());
    }

    /**
     * R62 (decision 129): the return of the whole selection, like the line: value at the start and the end of the
     * history; buys of the selected assets are paid in and sales and paid income taken out at their day; what accounts,
     * real assets and debts paid in counts at the month end (WealthHistory.otherFlows). A history from the first entry on
     * starts with what was paid in on that day.
     */
    private static PeriodReturn selectionReturn(List<PeriodReturn.Flow> income, List<? extends WealthHistory.Series> series,
            List<WealthHistory.Point> points, LocalDate from, LocalDate to, boolean fromFirst) {
        BigDecimal start = points.isEmpty() ? BigDecimal.ZERO
                : fromFirst ? points.get(0).paidIn() : points.get(0).value();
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
        series.stream().map(WealthHistory.Series::firstDay).filter(java.util.Objects::nonNull).forEach(dates::add);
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

    /** R86: the sold assets, which still count in the history; the last sold first. */
    private List<Sold> sold(WealthResponse wealth) {
        User owner = currentUser.get();
        if (owner.getWealthLevel() == WealthLevel.TOTAL) {
            return List.of();
        }
        LocalDate today = LocalDate.now(clock);
        Set<Long> held = wealth.depotList().stream().flatMap(d -> d.positions().stream())
                .map(p -> p.position().id()).collect(Collectors.toSet());
        Positions positions = Positions.load(owner, priceRepository, tradeRepository, transactionRepository,
                assetRepository, quoteRepository);
        return assetRepository.findByOwnerOrderByNameAsc(owner).stream()
                .filter(a -> positions.counts(a.getId()) && !held.contains(a.getId()))
                .map(a -> new Sold("A:" + a.getId(), a.getName(), positions.soldOn(a.getId(), today)))
                .sorted(Comparator.comparing(Sold::date, Comparator.nullsLast(Comparator.reverseOrder())))
                .toList();
    }

    /** R86: also an archived depot whose total values still count in the history is listed, with 0 €. */
    private List<WealthService.AccountItem> accounts(WealthResponse wealth) {
        List<WealthService.AccountItem> accounts = new ArrayList<>(wealth.accountList());
        Set<Long> known = accounts.stream().map(WealthService.AccountItem::id).collect(Collectors.toSet());
        wealth.depotList().stream().filter(WealthService.Depot::whole).forEach(d -> known.add(d.accountId()));
        depotTotals.load(currentUser.get()).values().stream().filter(d -> !known.contains(d.accountId()))
                .forEach(d -> accounts.add(new WealthService.AccountItem(d.accountId(), d.name(), AccountRole.DEPOT,
                        BigDecimal.ZERO)));
        return accounts;
    }

    /** The account of a depot is only its cash and has the depot's name. */
    private static String accountLabel(WealthService.AccountItem account) {
        return account.role() == AccountRole.DEPOT ? "Guthaben " + account.name() : account.name();
    }

    private List<Allocation.Item> items(WealthResponse wealth, AllocationBy by) {
        List<Allocation.Item> items = new ArrayList<>();
        for (WealthService.Depot depot : wealth.depotList()) {
            if (depot.whole()) {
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
        for (WealthService.AccountItem a : accounts(wealth)) {
            String key = "K:" + a.id();
            // As in the mockup: an account is risk class 1 and its own place, the cash of a depot is in its depot
            items.add(switch (by) {
                case ASSET -> new Allocation.Item(key, accountLabel(a), key, accountLabel(a), a.balance());
                case PLACE -> a.role() == AccountRole.DEPOT
                        ? new Allocation.Item(key, accountLabel(a), "D:" + a.id(), a.name(), a.balance())
                        : new Allocation.Item(key, a.name(), key, a.name(), a.balance());
                case RISK -> new Allocation.Item(key, a.name(), "S:1", "SRI 1", a.balance(), a.role());
                case CLASS -> new Allocation.Item(key, a.name(), "K", "Konten", a.balance(), a.role());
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
                    x.groupKey(), x.groupLabel(), x.value().add(y.value()), x.role()));
        }
        return new ArrayList<>(merged.values());
    }
}
