package io.github.mirco104.budget.wealth;

import io.github.mirco104.budget.bankaccount.BankAccount;
import io.github.mirco104.budget.wealth.Holdings.TradeKind;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/** Merging two depots (ticket #139): the trades of the source move to the target, its total values go. */
@Component
public class DepotMerge {

    private final SecurityTradeRepository tradeRepository;
    private final DepotValueRepository valueRepository;

    public DepotMerge(SecurityTradeRepository tradeRepository, DepotValueRepository valueRepository) {
        this.tradeRepository = tradeRepository;
        this.valueRepository = valueRepository;
    }

    public void merge(BankAccount source, BankAccount target) {
        Map<Long, List<SecurityTrade>> byAsset = tradeRepository.findAllOf(source.getOwner()).stream()
                .filter(in(source).or(in(target)))
                .collect(Collectors.groupingBy(t -> t.getAsset().getId()));
        byAsset.values().stream().filter(t -> t.stream().anyMatch(in(source)) && t.stream().anyMatch(in(target)))
                .forEach(DepotMerge::addOtherDepot);
        tradeRepository.flush();
        tradeRepository.moveDepot(source, target);
        valueRepository.deleteByAccount(source);
    }

    /**
     * R72: a holding sets the units of its own depot. In one depot it would replace those of the other one, so each
     * holding of the asset takes over what the other depot held at that point.
     */
    private static void addOtherDepot(List<SecurityTrade> trades) {
        Map<SecurityTrade, Holdings> merged = new LinkedHashMap<>();
        for (int i = 0; i < trades.size(); i++) {
            SecurityTrade trade = trades.get(i);
            if (trade.getKind() == TradeKind.HOLDING) {
                List<Holdings.Trade> other = new ArrayList<>();
                trades.subList(0, i).stream().filter(in(trade.getDepot()).negate()).forEach(t -> other.add(t.toTrade()));
                merged.put(trade, Holdings.sum(List.of(Holdings.of(other, LocalDate.MAX),
                        Holdings.of(List.of(trade.toTrade()), LocalDate.MAX))));
            }
        }
        merged.forEach((trade, sum) -> trade.set(trade.getDate(), TradeKind.HOLDING, sum.units(),
                sum.units().signum() == 0 ? BigDecimal.ZERO : Holdings.exactAverage(sum.cost(), sum.units()), BigDecimal.ZERO));
    }

    private static Predicate<SecurityTrade> in(BankAccount depot) {
        return t -> t.getDepot().getId().equals(depot.getId());
    }
}
