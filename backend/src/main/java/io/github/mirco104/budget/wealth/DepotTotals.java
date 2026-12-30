package io.github.mirco104.budget.wealth;

import io.github.mirco104.budget.bankaccount.AccountBalance;
import io.github.mirco104.budget.bankaccount.BankStatementRepository;
import io.github.mirco104.budget.transaction.Transaction;
import io.github.mirco104.budget.transaction.TransactionRepository;
import io.github.mirco104.budget.user.User;
import io.github.mirco104.budget.user.WealthLevel;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/** Loads the depots with total values (R75) with the balances and bookings of their accounts, for DepotSeries. */
@Component
class DepotTotals {

    private final DepotValueRepository valueRepository;
    private final BankStatementRepository statementRepository;
    private final TransactionRepository transactionRepository;
    private final SecurityTradeRepository tradeRepository;

    DepotTotals(DepotValueRepository valueRepository, BankStatementRepository statementRepository,
            TransactionRepository transactionRepository, SecurityTradeRepository tradeRepository) {
        this.valueRepository = valueRepository;
        this.statementRepository = statementRepository;
        this.transactionRepository = transactionRepository;
        this.tradeRepository = tradeRepository;
    }

    record Depot(long accountId, String name, List<AccountBalance.Statement> totals, List<AccountBalance.Statement> statements,
            List<DepotSeries.Booking> bookings) {

        /** assets: the selected ones; account: whether the account with its cash and totals is selected. */
        DepotSeries series(WealthLevel level, Positions positions, List<Asset> assets, boolean account) {
            return new DepotSeries(level, positions.tradeDates(accountId),
                    positions.series(accountId, assets), totals, statements, bookings, account);
        }
    }

    Map<Long, Depot> load(User owner) {
        return load(owner, null);
    }

    /** As if nothing was entered on the day without; null for all. */
    Map<Long, Depot> load(User owner, LocalDate without) {
        Map<Long, List<DepotValue>> values = valueRepository.findAllOf(owner).stream()
                .filter(v -> !v.getDate().equals(without))
                .collect(Collectors.groupingBy(v -> v.getAccount().getId(), LinkedHashMap::new, Collectors.toList()));
        if (values.isEmpty()) {
            return Map.of();
        }
        List<SecurityTrade> allTrades = tradeRepository.findAllOf(owner);
        Map<Long, Set<LocalDate>> holdingDays = SecurityTrade.holdingDays(allTrades);
        Map<Long, List<LocalDate>> trades = allTrades.stream()
                .collect(Collectors.groupingBy(t -> t.getDepot().getId(),
                        Collectors.mapping(SecurityTrade::getDate, Collectors.toList())));
        Map<Long, List<AccountBalance.Statement>> statements = statementRepository.findByOwnerOrderByDateAsc(owner).stream()
                .collect(Collectors.groupingBy(s -> s.getAccount().getId(),
                        Collectors.mapping(s -> s.statement(holdingDays), Collectors.toList())));
        Map<Long, List<DepotSeries.Booking>> bookings = transactionRepository.findAllWithAccount(owner).stream()
                .filter(t -> values.containsKey(t.getAccount().getId()))
                .collect(Collectors.groupingBy(t -> t.getAccount().getId(),
                        Collectors.mapping(DepotTotals::booking, Collectors.toList())));
        Map<Long, Depot> depots = new LinkedHashMap<>();
        values.forEach((id, list) -> {
            List<AccountBalance.Statement> counting = DepotSeries.counting(list.stream().map(DepotValue::toEntry).toList(),
                    trades.getOrDefault(id, List.of()));
            if (!counting.isEmpty()) {
                depots.put(id, new Depot(id, list.get(0).getAccount().getName(), counting,
                        statements.getOrDefault(id, List.of()), bookings.getOrDefault(id, List.of())));
            }
        });
        return depots;
    }

    // The money side of a trade (it has units) moves into the asset, also when an imported booking is no transfer (R70)
    private static DepotSeries.Booking booking(Transaction t) {
        return new DepotSeries.Booking(t.balanceEntry(), t.isTransfer() || t.getUnits() != null, t.getUnits() != null);
    }
}
