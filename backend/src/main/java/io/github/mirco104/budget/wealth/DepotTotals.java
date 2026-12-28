package io.github.mirco104.budget.wealth;

import io.github.mirco104.budget.bankaccount.AccountBalance;
import io.github.mirco104.budget.bankaccount.BankStatementRepository;
import io.github.mirco104.budget.transaction.Transaction;
import io.github.mirco104.budget.transaction.TransactionRepository;
import io.github.mirco104.budget.user.User;
import io.github.mirco104.budget.user.WealthLevel;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/** Loads the depots with total values (R75) with the balances and bookings of their accounts, for DepotSeries. */
@Component
class DepotTotals {

    private final DepotValueRepository valueRepository;
    private final BankStatementRepository statementRepository;
    private final TransactionRepository transactionRepository;

    DepotTotals(DepotValueRepository valueRepository, BankStatementRepository statementRepository,
            TransactionRepository transactionRepository) {
        this.valueRepository = valueRepository;
        this.statementRepository = statementRepository;
        this.transactionRepository = transactionRepository;
    }

    record Depot(long accountId, String name, List<NetWorth.Value> totals, List<AccountBalance.Statement> statements,
            List<DepotSeries.Booking> bookings) {

        /** assets: the selected ones; account: whether the account with its cash and totals is selected. */
        DepotSeries series(WealthLevel level, Positions positions, List<Asset> assets, boolean account) {
            return new DepotSeries(level, positions.tradeDates(accountId),
                    positions.series(accountId, assets), totals, statements, bookings, account);
        }
    }

    Map<Long, Depot> load(User owner) {
        Map<Long, List<DepotValue>> values = valueRepository.findAllOf(owner).stream()
                .filter(v -> !v.isConfirmsHoldings())
                .collect(Collectors.groupingBy(v -> v.getAccount().getId(), LinkedHashMap::new, Collectors.toList()));
        if (values.isEmpty()) {
            return Map.of();
        }
        Map<Long, List<AccountBalance.Statement>> statements = statementRepository.findByOwnerOrderByDateAsc(owner).stream()
                .collect(Collectors.groupingBy(s -> s.getAccount().getId(),
                        Collectors.mapping(s -> s.statement(), Collectors.toList())));
        Map<Long, List<DepotSeries.Booking>> bookings = transactionRepository.findAllWithAccount(owner).stream()
                .filter(t -> values.containsKey(t.getAccount().getId()))
                .collect(Collectors.groupingBy(t -> t.getAccount().getId(),
                        Collectors.mapping(DepotTotals::booking, Collectors.toList())));
        Map<Long, Depot> depots = new LinkedHashMap<>();
        values.forEach((id, list) -> depots.put(id, new Depot(id, list.get(0).getAccount().getName(),
                list.stream().map(DepotValue::toValue).toList(), statements.getOrDefault(id, List.of()),
                bookings.getOrDefault(id, List.of()))));
        return depots;
    }

    // The money side of a trade (it has units) moves into the asset, also when an imported booking is no transfer (R70)
    private static DepotSeries.Booking booking(Transaction t) {
        return new DepotSeries.Booking(t.getDate(), t.getAmount(), t.isTransfer() || t.getUnits() != null);
    }
}
