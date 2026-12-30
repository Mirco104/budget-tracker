package io.github.mirco104.budget.wealth;

import io.github.mirco104.budget.bankaccount.AccountOverviewService;
import io.github.mirco104.budget.bankaccount.AccountOverviewService.AccountLine;
import io.github.mirco104.budget.bankaccount.AccountRole;
import io.github.mirco104.budget.user.CurrentUser;
import io.github.mirco104.budget.user.User;
import io.github.mirco104.budget.user.WealthLevel;
import io.github.mirco104.budget.wealth.WealthItemService.ItemResponse;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * R55: the net worth of the signed-in user today with its parts: accounts, depots, real assets and debts. A depot whose
 * total value counts (R76), and every depot with the precision TOTAL (R83), is one value, assets and cash together.
 */
@Service
public class WealthService {

    private final AccountOverviewService accountOverviewService;
    private final AssetRepository assetRepository;
    private final AssetPriceRepository priceRepository;
    private final SecurityTradeRepository tradeRepository;
    private final WealthItemService itemService;
    private final CurrentUser currentUser;
    private final Clock clock;
    private final io.github.mirco104.budget.transaction.TransactionRepository transactionRepository;
    private final io.github.mirco104.budget.wealth.quote.QuoteRepository quoteRepository;
    private final DepotTotals depotTotals;

    public WealthService(AccountOverviewService accountOverviewService, AssetRepository assetRepository,
            AssetPriceRepository priceRepository, SecurityTradeRepository tradeRepository,
            WealthItemService itemService, CurrentUser currentUser, Clock clock,
            io.github.mirco104.budget.transaction.TransactionRepository transactionRepository,
            io.github.mirco104.budget.wealth.quote.QuoteRepository quoteRepository, DepotTotals depotTotals) {
        this.depotTotals = depotTotals;
        this.transactionRepository = transactionRepository;
        this.quoteRepository = quoteRepository;
        this.accountOverviewService = accountOverviewService;
        this.assetRepository = assetRepository;
        this.priceRepository = priceRepository;
        this.tradeRepository = tradeRepository;
        this.itemService = itemService;
        this.currentUser = currentUser;
        this.clock = clock;
    }

    /** An account with its balance (P11); for a depot account only its cash (R55), none for a depot as one value. */
    public record AccountItem(long id, String name, AccountRole role, BigDecimal balance) {
    }

    /** A position with its share of the depot's value in percent. */
    public record DepotPosition(Position position, BigDecimal share) {
    }

    /**
     * A depot (an account of the role Depot, or one that still holds assets): cash is the account balance, value the
     * sum of its positions (R55); performance and returnRate as in R60. With whole the depot is one value: value holds
     * the cash too, cash is 0, there are no positions, and cost is what was paid in (R75).
     */
    public record Depot(long accountId, String name, BigDecimal cash, BigDecimal value, BigDecimal cost,
            BigDecimal performance, BigDecimal returnRate, boolean priceMissing, BigDecimal income,
            List<DepotPosition> positions, boolean whole) {
    }

    /** accountsWithoutBalance (R110): their balance is not known, so they are in no sum and in no other list. */
    public record WealthResponse(
            LocalDate date, BigDecimal netWorth, BigDecimal accounts, BigDecimal depots, BigDecimal realAssets,
            BigDecimal debts, BigDecimal depotsCost, BigDecimal depotsPerformance, BigDecimal depotsReturnRate,
            BigDecimal depotsIncome,
            List<AccountItem> accountList, List<Depot> depotList, List<ItemResponse> realAssetList,
            List<ItemResponse> debtList, List<AccountRef> accountsWithoutBalance) {
    }

    public record AccountRef(long id, String name, AccountRole role) {
    }

    @Transactional(readOnly = true)
    public WealthResponse today() {
        User owner = currentUser.get();
        LocalDate today = LocalDate.now(clock);

        List<AccountLine> all = accountOverviewService.groups().stream().flatMap(group -> group.accounts().stream()).toList();
        List<AccountRef> withoutBalance = all.stream().filter(AccountLine::balanceMissing)
                .map(line -> new AccountRef(line.id(), line.name(), line.role())).toList();
        List<AccountLine> lines = all.stream().filter(line -> !line.balanceMissing())
                .filter(line -> !line.archived() || line.balance().signum() != 0)
                .toList();

        Positions positions = Positions.load(owner, priceRepository, tradeRepository, transactionRepository, assetRepository, quoteRepository);
        Map<Long, List<Position>> byDepot = new LinkedHashMap<>();
        for (AccountLine line : lines) {
            if (line.role() == AccountRole.DEPOT) {
                byDepot.put(line.id(), new ArrayList<>());
            }
        }
        Map<Long, DepotTotals.Depot> totals = depotTotals.load(owner);
        totals.keySet().forEach(id -> byDepot.putIfAbsent(id, new ArrayList<>()));
        List<Asset> assets = assetRepository.findByOwnerOrderByNameAsc(owner);
        // Decision 127: a position per asset and depot it has trades in
        for (Asset asset : assets) {
            for (long depotId : positions.depotsOf(asset.getId())) {
                byDepot.computeIfAbsent(depotId, id -> new ArrayList<>()).add(positions.of(asset, depotId, today));
            }
        }
        List<Depot> depots = new ArrayList<>();
        for (Map.Entry<Long, List<Position>> entry : byDepot.entrySet()) {
            AccountLine line = lines.stream().filter(l -> l.id() == entry.getKey()).findFirst().orElse(null);
            List<Position> held = entry.getValue().stream()
                    .filter(p -> p.units().signum() > 0)
                    .sorted(Comparator.comparing(Position::value).reversed())
                    .toList();
            BigDecimal value = sum(held.stream().map(Position::value).toList());
            BigDecimal cost = sum(held.stream().map(Position::cost).toList());
            BigDecimal cash = line == null ? BigDecimal.ZERO.setScale(2) : line.balance();
            DepotTotals.Depot total = totals.get(entry.getKey());
            String name = line != null ? line.name() : total != null ? total.name()
                    : entry.getValue().isEmpty() ? "" : entry.getValue().get(0).depotName();
            BigDecimal income = sum(entry.getValue().stream().map(Position::income).toList());
            boolean priceMissing = held.stream().anyMatch(Position::priceMissing);
            DepotSeries series = total == null ? null : total.series(owner.getWealthLevel(), positions, assets, true);
            if (series != null && series.totalCounts(today)) {
                BigDecimal whole = sum(List.of(series.valueOn(today)));
                depots.add(whole(entry.getKey(), name, whole,
                        sum(java.util.stream.Stream.concat(java.util.stream.Stream.of(series.opening()),
                                series.payments().stream().filter(f -> !f.date().isAfter(today))
                                        .map(PeriodReturn.Flow::amount)).toList()), false, income));
                continue;
            }
            if (owner.getWealthLevel() == WealthLevel.TOTAL) {
                depots.add(whole(entry.getKey(), name, value.add(cash), cost.add(cash), priceMissing, income));
                continue;
            }
            BigDecimal performance = value.subtract(cost);
            depots.add(new Depot(entry.getKey(), name, cash, value, cost, performance,
                    AssetService.percent(performance, cost), priceMissing, income,
                    held.stream().map(p -> new DepotPosition(p, AssetService.percent(p.value(), value))).toList(), false));
        }
        Set<Long> whole = depots.stream().filter(Depot::whole).map(Depot::accountId).collect(Collectors.toSet());
        List<AccountItem> accounts = lines.stream().filter(line -> !whole.contains(line.id()))
                .map(line -> new AccountItem(line.id(), line.name(), line.role(), line.balance()))
                .toList();
        BigDecimal accountTotal = sum(accounts.stream().map(AccountItem::balance).toList());
        BigDecimal depotValue = sum(depots.stream().map(Depot::value).toList());
        BigDecimal depotCost = sum(depots.stream().map(Depot::cost).toList());

        List<ItemResponse> items = itemService.findAll();
        List<ItemResponse> realAssets = items.stream().filter(i -> i.kind() == WealthItemKind.REAL).toList();
        List<ItemResponse> debts = items.stream().filter(i -> i.kind() == WealthItemKind.DEBT).toList();
        BigDecimal realTotal = sum(realAssets.stream().map(ItemResponse::value).toList());
        BigDecimal debtTotal = sum(debts.stream().map(ItemResponse::value).toList());

        NetWorth net = NetWorth.of(accountTotal, depotValue, realTotal, debtTotal);
        return new WealthResponse(today, net.total(), accountTotal, depotValue, realTotal, debtTotal, depotCost,
                depotValue.subtract(depotCost), AssetService.percent(depotValue.subtract(depotCost), depotCost),
                sum(depots.stream().map(Depot::income).toList()),
                accounts, depots, realAssets, debts, withoutBalance);
    }

    private static Depot whole(long accountId, String name, BigDecimal value, BigDecimal paidIn, boolean priceMissing,
            BigDecimal income) {
        BigDecimal performance = value.subtract(paidIn);
        return new Depot(accountId, name, BigDecimal.ZERO.setScale(2), value, paidIn, performance,
                AssetService.percent(performance, paidIn), priceMissing, income, List.of(), true);
    }

    private static BigDecimal sum(List<BigDecimal> amounts) {
        return amounts.stream().reduce(BigDecimal.ZERO, BigDecimal::add).setScale(2, RoundingMode.HALF_UP);
    }
}
