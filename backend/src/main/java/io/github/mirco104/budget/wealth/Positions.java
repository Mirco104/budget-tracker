package io.github.mirco104.budget.wealth;

import io.github.mirco104.budget.user.User;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** Loads the prices and trades of all assets of a user once and builds their positions (R60, R61). */
final class Positions {

    /** A trade with the depot it belongs to (decision 127). */
    private record DepotTrade(long depotId, Holdings.Trade trade) {
    }

    private final Map<Long, List<Valuation.Price>> prices;
    private final Map<Long, List<DepotTrade>> trades;
    private final Map<Long, Map<Long, BigDecimal>> income;
    private final Map<Long, String> depotNames;
    private final Map<Long, List<Long>> incomeDepots;

    private Positions(Map<Long, List<Valuation.Price>> prices, Map<Long, List<DepotTrade>> trades,
            Map<Long, Map<Long, BigDecimal>> income, Map<Long, String> depotNames, Map<Long, List<Long>> incomeDepots) {
        this.prices = prices;
        this.trades = trades;
        this.income = income;
        this.depotNames = depotNames;
        this.incomeDepots = incomeDepots;
    }

    static Positions load(User owner, AssetPriceRepository priceRepository,
            SecurityTradeRepository tradeRepository,
            io.github.mirco104.budget.transaction.TransactionRepository transactionRepository,
            AssetRepository assetRepository, io.github.mirco104.budget.wealth.quote.QuoteRepository quoteRepository) {
        Map<Long, List<Valuation.Price>> byHand = priceRepository.findAllOf(owner).stream()
                .collect(Collectors.groupingBy(p -> p.getAsset().getId(),
                        Collectors.mapping(p -> new Valuation.Price(p.getDate(), p.getPrice()), Collectors.toList())));
        // R61: an automatic asset takes the prices of its source and those by hand
        List<Asset> automatic = assetRepository.findByOwnerOrderByNameAsc(owner).stream()
                .filter(a -> a.getPriceMode() == PriceMode.AUTO && a.getSourceKey() != null)
                .toList();
        Map<String, List<Valuation.Price>> quotes = automatic.isEmpty() ? Map.of()
                : quoteRepository.findByKeys(automatic.stream().map(Asset::getSourceKey).distinct().toList()).stream()
                        .collect(Collectors.groupingBy(q -> q.getSourceKey(),
                                Collectors.mapping(q -> new Valuation.Price(q.getDate(), q.getPrice()),
                                        Collectors.toList())));
        Map<Long, List<Valuation.Price>> prices = new java.util.HashMap<>(byHand);
        for (Asset asset : automatic) {
            prices.put(asset.getId(), Valuation.merge(quotes.getOrDefault(asset.getSourceKey(), List.of()),
                    byHand.getOrDefault(asset.getId(), List.of())));
        }
        Map<Long, List<DepotTrade>> trades = new java.util.HashMap<>();
        Map<Long, String> depotNames = new java.util.HashMap<>();
        for (SecurityTrade t : tradeRepository.findAllOf(owner)) {
            trades.computeIfAbsent(t.getAsset().getId(), k -> new java.util.ArrayList<>())
                    .add(new DepotTrade(t.getDepot().getId(), t.toTrade()));
            depotNames.putIfAbsent(t.getDepot().getId(), t.getDepot().getName());
        }
        // R59: income per asset and account; on a depot account it belongs to the position in that depot
        Map<Long, Map<Long, BigDecimal>> income = new java.util.HashMap<>();
        // Income on a depot account makes a position there, also without a trade
        Map<Long, List<Long>> incomeDepots = new java.util.HashMap<>();
        for (Object[] row : transactionRepository.sumIncomePerAsset(owner)) {
            long assetId = (Long) row[0];
            long accountId = (Long) row[1];
            income.computeIfAbsent(assetId, k -> new java.util.HashMap<>())
                    .put(accountId, ((BigDecimal) row[4]).setScale(2, java.math.RoundingMode.HALF_UP));
            if (row[2] == io.github.mirco104.budget.bankaccount.AccountRole.DEPOT) {
                incomeDepots.computeIfAbsent(assetId, k -> new java.util.ArrayList<>()).add(accountId);
                depotNames.putIfAbsent(accountId, (String) row[3]);
            }
        }
        return new Positions(prices, trades, income, depotNames, incomeDepots);
    }

    /** All trades of an asset over its depots. */
    List<Holdings.Trade> trades(long assetId) {
        return trades.getOrDefault(assetId, List.of()).stream().map(DepotTrade::trade).toList();
    }

    /** The trades of an asset in one depot. */
    List<Holdings.Trade> trades(long assetId, long depotId) {
        return trades.getOrDefault(assetId, List.of()).stream().filter(t -> t.depotId() == depotId)
                .map(DepotTrade::trade).toList();
    }

    List<Valuation.Price> prices(long assetId) {
        return prices.getOrDefault(assetId, List.of());
    }

    /**
     * Decision 127: the depots an asset has trades in, in the order of their first trade, then the depots with income
     * of the asset.
     */
    List<Long> depotsOf(long assetId) {
        return java.util.stream.Stream.concat(
                        trades.getOrDefault(assetId, List.of()).stream().map(DepotTrade::depotId),
                        incomeDepots.getOrDefault(assetId, List.of()).stream())
                .distinct().toList();
    }

    /** The asset over all its depots. */
    Position of(Asset asset, LocalDate day) {
        BigDecimal assetIncome = income.getOrDefault(asset.getId(), Map.of()).values().stream()
                .reduce(BigDecimal.ZERO.setScale(2), BigDecimal::add);
        return position(asset, null, trades(asset.getId()), assetIncome, day);
    }

    /**
     * The position of the asset in one depot. Its income is the income booked on that depot account; income on another
     * account (e.g. a dividend paid to the everyday account) belongs to the first depot of the asset.
     */
    Position of(Asset asset, long depotId, LocalDate day) {
        List<Long> depots = depotsOf(asset.getId());
        BigDecimal positionIncome = BigDecimal.ZERO.setScale(2);
        for (Map.Entry<Long, BigDecimal> entry : income.getOrDefault(asset.getId(), Map.of()).entrySet()) {
            boolean here = entry.getKey() == depotId
                    || (!depots.contains(entry.getKey()) && !depots.isEmpty() && depots.get(0) == depotId);
            if (here) {
                positionIncome = positionIncome.add(entry.getValue());
            }
        }
        return position(asset, depotId, trades(asset.getId(), depotId), positionIncome, day);
    }

    private Position position(Asset asset, Long depotId, List<Holdings.Trade> assetTrades, BigDecimal assetIncome,
            LocalDate day) {
        Holdings holdings = Holdings.of(assetTrades, day);
        List<Valuation.Price> assetPrices = prices.getOrDefault(asset.getId(), List.of());
        Valuation.Price price = Valuation.priceOn(assetPrices, day);
        BigDecimal value = Valuation.value(holdings.units(), assetPrices, day);
        boolean missing = value == null;
        if (missing) {
            value = holdings.cost();
        }
        BigDecimal performance = value.subtract(holdings.cost());
        List<Position.DepotUnits> depots = depotsOf(asset.getId()).stream()
                .map(id -> new Position.DepotUnits(id, depotNames.get(id),
                        Holdings.of(trades(asset.getId(), id), day).units()))
                .toList();
        return new Position(asset.getId(), asset.getName(), asset.getIsin(), asset.getSymbol(), asset.getAssetClass(),
                asset.getSri(), asset.getKidSri(), asset.getSriSource(), asset.getPriceMode(),
                depotId, depotId == null ? null : depotNames.get(depotId), holdings.units(), holdings.cost(),
                holdings.averagePrice(), price == null ? null : price.price(), price == null ? null : price.date(),
                value, missing, performance, AssetService.percent(performance, holdings.cost()), holdings.realized(),
                assetIncome, depots);
    }
}
