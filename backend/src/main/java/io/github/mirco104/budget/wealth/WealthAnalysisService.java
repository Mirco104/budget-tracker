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
import io.github.mirco104.budget.wealth.Holdings.TradeKind;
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

    public WealthAnalysisService(WealthService wealthService, AccountOverviewService accountOverviewService,
            AssetRepository assetRepository, AssetPriceRepository priceRepository,
            SecurityTradeRepository tradeRepository, TransactionRepository transactionRepository,
            QuoteRepository quoteRepository, WealthValueRepository valueRepository, UserRepository userRepository,
            CurrentUser currentUser, Clock clock) {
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
     * notIncluded are the selected accounts below zero (decision 133).
     */
    public record AllocationResponse(AllocationBy by, BigDecimal total, List<Allocation.Group> groups,
            List<Allocation.NotIncluded> notIncluded, List<String> excluded, boolean hasDebts) {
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
        List<Allocation.Item> accounts = wealth.accountList().stream()
                .map(a -> new Allocation.Item("K:" + a.id(), a.name(), "K", "Konten", a.balance()))
                .toList();
        BigDecimal total = items.stream().filter(i -> !excluded.contains(i.key())).map(Allocation.Item::value)
                .reduce(BigDecimal.ZERO, BigDecimal::add).setScale(2, java.math.RoundingMode.HALF_UP);
        return new AllocationResponse(by, total, Allocation.of(items, excluded),
                Allocation.notIncluded(accounts, excluded), List.copyOf(excluded),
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
        Positions positions = Positions.load(owner, priceRepository, tradeRepository, transactionRepository,
                assetRepository, quoteRepository);

        List<Asset> assets = assetRepository.findByOwnerOrderByNameAsc(owner).stream()
                .filter(a -> !excluded.contains("A:" + a.getId()))
                .toList();
        List<AccountHistory> accounts = accountOverviewService.histories().stream()
                .filter(a -> !excluded.contains("K:" + a.id()))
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

        LocalDate first = firstEntry(assets, positions, accounts, realAssets, subtractDebts ? debts : List.of());
        LocalDate from = period.from(today, first);
        List<LocalDate> days = WealthHistory.days(from, today);
        Map<LocalDate, BigDecimal> cash = new HashMap<>();
        for (LocalDate day : days) {
            BigDecimal sum = BigDecimal.ZERO;
            for (AccountHistory account : accounts) {
                sum = sum.add(AccountBalance.balance(lastStatement(account.statements(), day), account.entries(), day));
            }
            cash.put(day, sum);
        }
        List<WealthHistory.AssetSeries> series = assets.stream()
                .map(a -> new WealthHistory.AssetSeries(positions.trades(a.getId()), positions.prices(a.getId())))
                .toList();
        List<WealthHistory.Point> points = WealthHistory.points(days, series, realAssets, debts, cash, subtractDebts);

        PeriodReturn returns = selectionReturn(owner, assets, series, points, from, today);
        return new HistoryResponse(period, subtractDebts, points, returns.performance(), returns.returnRate(),
                returns.perYear());
    }

    /**
     * R62 (decision 129): the return of the whole selection, like the line: value at the start and the end of the
     * history; buys of the selected assets are paid in and sales and paid income taken out at their day; what accounts,
     * real assets and debts paid in counts at the month end (WealthHistory.otherFlows).
     */
    private PeriodReturn selectionReturn(User owner, List<Asset> assets, List<WealthHistory.AssetSeries> series,
            List<WealthHistory.Point> points, LocalDate from, LocalDate to) {
        BigDecimal start = points.isEmpty() ? BigDecimal.ZERO : points.get(0).value();
        BigDecimal end = points.isEmpty() ? BigDecimal.ZERO : points.get(points.size() - 1).value();
        List<PeriodReturn.Flow> flows = new ArrayList<>(WealthHistory.otherFlows(points, series));
        for (WealthHistory.AssetSeries s : series) {
            for (Holdings.Trade t : s.trades()) {
                if (t.date().isAfter(from) && !t.date().isAfter(to)) {
                    BigDecimal amount = t.units().multiply(t.price());
                    BigDecimal fee = t.fee() == null ? BigDecimal.ZERO : t.fee();
                    flows.add(new PeriodReturn.Flow(t.date(),
                            t.kind() == TradeKind.SELL ? amount.subtract(fee).negate() : amount.add(fee)));
                }
            }
        }
        Set<Long> ids = assets.stream().map(Asset::getId).collect(Collectors.toSet());
        for (Transaction income : transactionRepository.findAssetIncomeBetween(owner, from.plusDays(1), to)) {
            if (ids.contains(income.getAsset().getId())) {
                flows.add(new PeriodReturn.Flow(income.getDate(), income.getAmount().negate()));
            }
        }
        return PeriodReturn.of(start, end, flows, from, to);
    }

    private static AccountBalance.Statement lastStatement(List<AccountBalance.Statement> statements, LocalDate day) {
        AccountBalance.Statement last = null;
        for (AccountBalance.Statement s : statements) {
            if (!s.date().isAfter(day) && (last == null || s.date().isAfter(last.date()))) {
                last = s;
            }
        }
        return last;
    }

    private static LocalDate firstEntry(List<Asset> assets, Positions positions, List<AccountHistory> accounts,
            List<List<NetWorth.Value>> realAssets, List<List<NetWorth.Value>> debts) {
        List<LocalDate> dates = new ArrayList<>();
        assets.forEach(a -> positions.trades(a.getId()).forEach(t -> dates.add(t.date())));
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

    private static List<Allocation.Item> items(WealthResponse wealth, AllocationBy by) {
        List<Allocation.Item> items = new ArrayList<>();
        for (WealthService.Depot depot : wealth.depotList()) {
            for (WealthService.DepotPosition dp : depot.positions()) {
                Position p = dp.position();
                String key = "A:" + p.id();
                switch (by) {
                    case CLASS -> items.add(new Allocation.Item(key, p.name(), "C:" + p.assetClass(),
                            CLASS_LABELS.get(p.assetClass()), p.value()));
                    case ASSET -> items.add(new Allocation.Item(key, p.name(), key, p.name(), p.value()));
                    case RISK -> items.add(new Allocation.Item(key, p.name(), "S:" + p.sri(), "SRI " + p.sri(), p.value()));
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
