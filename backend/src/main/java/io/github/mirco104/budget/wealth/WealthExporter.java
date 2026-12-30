package io.github.mirco104.budget.wealth;

import io.github.mirco104.budget.user.User;
import io.github.mirco104.budget.wealth.WealthExport.AllowanceExport;
import io.github.mirco104.budget.wealth.WealthExport.AssetExport;
import io.github.mirco104.budget.wealth.WealthExport.DatedAmount;
import io.github.mirco104.budget.wealth.WealthExport.DepotValueExport;
import io.github.mirco104.budget.wealth.WealthExport.ItemExport;
import io.github.mirco104.budget.wealth.WealthExport.OrderExport;
import io.github.mirco104.budget.wealth.WealthExport.RunExport;
import io.github.mirco104.budget.wealth.WealthExport.SplitExport;
import io.github.mirco104.budget.wealth.WealthExport.TradeExport;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/** US16: collects the whole wealth part of a user for the export; the counterpart of WealthCleanup. */
@Component
public class WealthExporter {

    private final SecurityTradeRepository tradeRepository;
    private final AssetPriceRepository priceRepository;
    private final AssetRepository assetRepository;
    private final WealthValueRepository valueRepository;
    private final WealthItemRepository itemRepository;
    private final SavingsPlanSplitRepository splitRepository;
    private final SavingsPlanRunRepository runRepository;
    private final TaxAllowanceRepository allowanceRepository;
    private final ExemptionOrderRepository orderRepository;
    private final DepotValueRepository depotValueRepository;

    public WealthExporter(SecurityTradeRepository tradeRepository, AssetPriceRepository priceRepository,
            AssetRepository assetRepository, WealthValueRepository valueRepository,
            WealthItemRepository itemRepository, SavingsPlanSplitRepository splitRepository,
            SavingsPlanRunRepository runRepository, TaxAllowanceRepository allowanceRepository,
            ExemptionOrderRepository orderRepository, DepotValueRepository depotValueRepository) {
        this.tradeRepository = tradeRepository;
        this.priceRepository = priceRepository;
        this.assetRepository = assetRepository;
        this.valueRepository = valueRepository;
        this.itemRepository = itemRepository;
        this.splitRepository = splitRepository;
        this.runRepository = runRepository;
        this.allowanceRepository = allowanceRepository;
        this.orderRepository = orderRepository;
        this.depotValueRepository = depotValueRepository;
    }

    public WealthExport exportOf(User user) {
        Map<Long, List<DatedAmount>> prices = priceRepository.findAllOf(user).stream().collect(Collectors.groupingBy(
                p -> p.getAsset().getId(),
                Collectors.mapping(p -> new DatedAmount(p.getDate(), p.getPrice()), Collectors.toList())));
        Map<Long, List<DatedAmount>> values = valueRepository.findAllOf(user).stream().collect(Collectors.groupingBy(
                v -> v.getItem().getId(),
                Collectors.mapping(v -> new DatedAmount(v.getDate(), v.getAmount()), Collectors.toList())));
        return new WealthExport(
                assetRepository.findByOwnerOrderByNameAsc(user).stream()
                        .map(a -> new AssetExport(a.getName(), a.getIsin(), a.getSymbol(), a.getAssetClass(), a.getSri(),
                                a.getKidSri(), a.getSriSource(), a.getPriceMode(), a.getSourceKey(), a.isArchived(),
                                prices.getOrDefault(a.getId(), List.of())))
                        .toList(),
                tradeRepository.findAllOf(user).stream()
                        .map(t -> new TradeExport(t.getDate(), t.getKind(), t.getAsset().getName(), t.getDepot().getName(),
                                t.getUnits(), t.getPrice(), t.getAmount(), t.getFee(), t.getTransaction() != null,
                                t.getSavingsPlanRun() == null ? null : run(t.getSavingsPlanRun())))
                        .toList(),
                depotValueRepository.findForExport(user).stream()
                        .map(v -> new DepotValueExport(v.getAccount().getName(), v.getDate(), v.getAmount(),
                                v.isConfirmsHoldings()))
                        .toList(),
                itemRepository.findByOwnerOrderByNameAsc(user).stream()
                        .map(i -> new ItemExport(i.getName(), i.getKind(), i.getItemClass(),
                                i.getLinkedItem() == null ? null : i.getLinkedItem().getName(), i.isArchived(),
                                values.getOrDefault(i.getId(), List.of())))
                        .toList(),
                splitRepository.findAllOf(user).stream()
                        .map(s -> new SplitExport(s.getItemKey(), s.getValidFrom(), s.getValidTo(), s.getAsset().getName(),
                                s.getAmount()))
                        .toList(),
                runRepository.findAllOf(user).stream().map(WealthExporter::run).toList(),
                allowanceRepository.findAllOf(user).stream()
                        .map(a -> new AllowanceExport(a.getYear(), a.getAmount())).toList(),
                orderRepository.findAllOf(user).stream()
                        .map(o -> new OrderExport(o.getYear(), o.getBank().getName(), o.getAmount(), o.getBrokerUsed(),
                                o.getBrokerDate()))
                        .toList());
    }

    private static RunExport run(SavingsPlanRun run) {
        SavingsPlan.Answer answer = run.toAnswer();
        return new RunExport(run.getItemKey(), answer.month(), answer.date(), answer.state());
    }
}
