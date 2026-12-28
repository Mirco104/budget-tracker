package io.github.mirco104.budget.wealth;

import io.github.mirco104.budget.user.User;
import org.springframework.stereotype.Component;

/** US16: deletes the whole wealth part of a user, before the accounts and bookings it refers to. */
@Component
public class WealthCleanup {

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

    public WealthCleanup(SecurityTradeRepository tradeRepository, AssetPriceRepository priceRepository,
            AssetRepository assetRepository, WealthValueRepository valueRepository,
            WealthItemRepository itemRepository, SavingsPlanSplitRepository splitRepository,
            SavingsPlanRunRepository runRepository, TaxAllowanceRepository allowanceRepository,
            ExemptionOrderRepository orderRepository, DepotValueRepository depotValueRepository) {
        this.depotValueRepository = depotValueRepository;
        this.allowanceRepository = allowanceRepository;
        this.orderRepository = orderRepository;
        this.splitRepository = splitRepository;
        this.runRepository = runRepository;
        this.tradeRepository = tradeRepository;
        this.priceRepository = priceRepository;
        this.assetRepository = assetRepository;
        this.valueRepository = valueRepository;
        this.itemRepository = itemRepository;
    }

    public void deleteAllOf(User user) {
        allowanceRepository.deleteByOwner(user);
        orderRepository.deleteByOwner(user);
        splitRepository.deleteByOwner(user);
        runRepository.deleteByOwner(user);
        tradeRepository.deleteByOwner(user);
        depotValueRepository.deleteByOwner(user);
        priceRepository.deleteByOwner(user);
        assetRepository.deleteByOwner(user);
        valueRepository.deleteByOwner(user);
        itemRepository.unlinkAll(user);
        itemRepository.deleteByOwner(user);
    }
}
