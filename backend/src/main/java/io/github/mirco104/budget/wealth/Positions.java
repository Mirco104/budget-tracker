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
            io.github.mirco104.budget.transaction.TransactionRepository transactionRepository) {
        Map<Long, List<Valuation.Price>> prices = priceRepository.findAllOf(owner).stream()
                .collect(Collectors.groupingBy(p -> p.getAsset().getId(),
                        Collectors.mapping(p -> new Valuation.Price(p.getDate(), p.getPrice()), Collectors.toList())));
        Map<Long, List<Holdings.Trade>> trades = tradeRepository.findAllOf(owner).stream()
                .collect(Collectors.groupingBy(t -> t.getAsset().getId(),
                        Collectors.mapping(SecurityTrade::toTrade, Collectors.toList())));
        Map<Long, BigDecimal> income = new java.util.HashMap<>();
        for (Object[] row : transactionRepository.sumIncomePerAsset(owner)) {
            income.put((Long) row[0], ((BigDecimal) row[1]).setScale(2, java.math.RoundingMode.HALF_UP));
        }
        return new Positions(prices, trades, income);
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
