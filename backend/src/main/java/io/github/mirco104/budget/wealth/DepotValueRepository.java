package io.github.mirco104.budget.wealth;

import io.github.mirco104.budget.bankaccount.BankAccount;
import io.github.mirco104.budget.user.User;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface DepotValueRepository extends JpaRepository<DepotValue, Long> {

    /** Only of accounts that still are depots; after a change of the role the values stay, without counting. */
    @Query("""
            select v from DepotValue v join fetch v.account a
            where v.owner = :owner and a.role = io.github.mirco104.budget.bankaccount.AccountRole.DEPOT
            order by v.date asc
            """)
    List<DepotValue> findAllOf(User owner);

    /** US16: every value for the export, also of an account that is no depot any more. */
    @Query("select v from DepotValue v join fetch v.account where v.owner = :owner order by v.date, v.id")
    List<DepotValue> findForExport(User owner);

    Optional<DepotValue> findByAccountAndDate(BankAccount account, LocalDate date);

    boolean existsByAccount(BankAccount account);

    @Modifying
    @Query("delete from DepotValue v where v.owner = :owner")
    void deleteByOwner(User owner);

    /** Merging accounts: like the balances from the bank, the total values of the merged account go (ticket #139). */
    @Modifying(flushAutomatically = true)
    @Query("delete from DepotValue v where v.account = :account")
    void deleteByAccount(BankAccount account);
}
