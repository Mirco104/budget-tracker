package io.github.mirco104.budget.wealth;

import io.github.mirco104.budget.user.User;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface SecurityTradeRepository extends JpaRepository<SecurityTrade, Long> {

    @Query("select t from SecurityTrade t where t.owner = :owner order by t.date asc, t.id asc")
    List<SecurityTrade> findAllOf(User owner);

    List<SecurityTrade> findByAssetOrderByDateAscIdAsc(Asset asset);

    /** R74: the holdings of a depot on a day, which a second save replaces. */
    @Query("""
            select t from SecurityTrade t
            where t.depot = :depot and t.date = :date
              and t.kind = io.github.mirco104.budget.wealth.Holdings.TradeKind.HOLDING
            """)
    List<SecurityTrade> findHoldings(io.github.mirco104.budget.bankaccount.BankAccount depot, java.time.LocalDate date);

    java.util.Optional<SecurityTrade> findByIdAndOwner(Long id, User owner);

    @Query("select t.transaction.id from SecurityTrade t where t.owner = :owner and t.transaction is not null")
    java.util.Set<Long> findLinkedTransactionIds(User owner);

    @Modifying
    @Query("delete from SecurityTrade t where t.owner = :owner")
    void deleteByOwner(User owner);

    /** An account with trades is in use as a depot (decision 127). */
    boolean existsByDepot(io.github.mirco104.budget.bankaccount.BankAccount depot);

    /** Merging accounts: the trades of the source depot go to the target (decision 127). */
    @org.springframework.data.jpa.repository.Modifying
    @Query("update SecurityTrade t set t.depot = :target where t.depot = :source")
    void moveDepot(io.github.mirco104.budget.bankaccount.BankAccount source,
            io.github.mirco104.budget.bankaccount.BankAccount target);
}
