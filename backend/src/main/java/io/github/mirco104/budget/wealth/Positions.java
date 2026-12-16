package io.github.mirco104.budget.wealth;

import io.github.mirco104.budget.user.User;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** Loads the prices and trades of all assets of a user once and builds their positions (R60, R61). */
final class Positions {

    private final Map<Long, List<Valuation.Price>> prices;
    private final Map<Long, List<Holdings.Trade>> trades;
    private final Map<Long, BigDecimal> income;

    private Positions(Map<Long, List<Valuation.Price>> prices, Map<Long, List<Holdings.Trade>> trades,
            Map<Long, BigDecimal> income) {
        this.prices = prices;
        this.trades = trades;
        this.income = income;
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
        Map<Long, List<Holdings.Trade>> trades = tradeRepository.findAllOf(owner).stream()
                .collect(Collectors.groupingBy(t -> t.getAsset().getId(),
                        Collectors.mapping(SecurityTrade::toTrade, Collectors.toList())));
        Map<Long, BigDecimal> income = new java.util.HashMap<>();
        for (Object[] row : transactionRepository.sumIncomePerAsset(owner)) {
            income.put((Long) row[0], ((BigDecimal) row[1]).setScale(2, java.math.RoundingMode.HALF_UP));
        }
        return new Positions(prices, trades, income);
    }

    List<Holdings.Trade> trades(long assetId) {
        return trades.getOrDefault(assetId, List.of());
    }

    List<Valuation.Price> prices(long assetId) {
        return prices.getOrDefault(assetId, List.of());
    }

    Position of(Asset asset, LocalDate day) {
        Holdings holdings = Holdings.of(trades.getOrDefault(asset.getId(), List.of()), day);
        List<Valuation.Price> assetPrices = prices.getOrDefault(asset.getId(), List.of());
        Valuation.Price price = Valuation.priceOn(assetPrices, day);
        BigDecimal value = Valuation.value(holdings.units(), assetPrices, day);
        boolean missing = value == null;
        if (missing) {
            value = holdings.cost();
        }
        BigDecimal performance = value.subtract(holdings.cost());
        return new Position(asset.getId(), asset.getName(), asset.getIsin(), asset.getSymbol(), asset.getAssetClass(),
                asset.getSri(), asset.getKidSri(), asset.getSriSource(), asset.getPriceMode(),
                asset.getDepot().getId(), asset.getDepot().getName(), holdings.units(), holdings.cost(),
                holdings.averagePrice(), price == null ? null : price.price(), price == null ? null : price.date(),
                value, missing, performance, AssetService.percent(performance, holdings.cost()), holdings.realized(),
                income.getOrDefault(asset.getId(), BigDecimal.ZERO.setScale(2)));
    }
}
