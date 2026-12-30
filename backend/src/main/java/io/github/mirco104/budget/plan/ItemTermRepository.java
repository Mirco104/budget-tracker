package io.github.mirco104.budget.plan;

import io.github.mirco104.budget.transaction.Transaction;
import io.github.mirco104.budget.user.User;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface ItemTermRepository extends JpaRepository<ItemTerm, Long> {

    List<ItemTerm> findByOwner(User owner);

    @Query("select t from ItemTerm t where t.owner = :owner and t.termDate between :from and :to")
    List<ItemTerm> findBetween(User owner, LocalDate from, LocalDate to);

    Optional<ItemTerm> findByOwnerAndItemKeyAndTermDate(User owner, UUID itemKey, LocalDate termDate);

    Optional<ItemTerm> findByTransaction(Transaction transaction);

    @Query("select t.transaction.id from ItemTerm t where t.transaction.id in :ids")
    List<Long> findLinkedTransactionIds(Collection<Long> ids);

    /** The bookings of the period that are linked to a term, however far away it is. */
    @Query("""
            select t.transaction.id from ItemTerm t
            where t.owner = :owner and t.transaction.date between :from and :to
            """)
    List<Long> findLinkedTransactionIds(User owner, LocalDate from, LocalDate to);

    /** R104: the terms up from a day whose booking lies before their day and at most on the last day of the period. */
    @Query("""
            select t from ItemTerm t join fetch t.transaction b
            where t.owner = :owner and t.termDate >= :from and b.date <= :to and b.date < t.termDate
            """)
    List<ItemTerm> findBookedBefore(User owner, LocalDate from, LocalDate to);

    /** P5, R104: the linked expenses booked in the period, however far away their term is. */
    @Query("""
            select t.transaction.id from ItemTerm t
            where t.owner = :owner and t.transaction.amount < 0 and t.transaction.date between :from and :to
            """)
    List<Long> findLinkedExpenseIds(User owner, LocalDate from, LocalDate to);

    /** R104: the last term with a booking, which may be ticked off long before its day; null without one. */
    @Query("select max(t.termDate) from ItemTerm t where t.owner = :owner and t.transaction is not null")
    LocalDate findLastLinkedDate(User owner);

    @Modifying
    @Query("delete from ItemTerm t where t.owner = :owner and t.itemKey = :itemKey")
    void deleteByItemKey(User owner, UUID itemKey);

    /** R109: the terms whose automatic entry a booking of the import replaced. */
    @Query("select t from ItemTerm t join fetch t.transaction x where x.importBatch = :batch and x.entryOrder is not null")
    List<ItemTerm> findReplacedByBatch(io.github.mirco104.budget.importer.ImportBatch batch);

    /** US34: links to the bookings of an import go with the import, so their terms are open again. */
    @Modifying
    @Query("delete from ItemTerm t where t.transaction.id in (select x.id from Transaction x where x.importBatch = :batch)")
    void deleteLinkedToBatch(io.github.mirco104.budget.importer.ImportBatch batch);

    @Modifying
    @Query("delete from ItemTerm t where t.itemKey in :keys")
    void deleteByItemKeys(Collection<UUID> keys);

    @Modifying
    @Query("delete from ItemTerm t where t.owner = :owner")
    void deleteByOwner(User owner);

    // Ticket #139: a term keeps its row without the deleted booking, like after deleting it by hand (P6)
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update ItemTerm t set t.transaction = null where t.transaction.id in :ids")
    void unlinkTransactions(Collection<Long> ids);
}
