package io.github.mirco104.budget.plan;

import io.github.mirco104.budget.user.User;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface PlannedItemRepository extends JpaRepository<PlannedItem, Long> {

    // Fetches category, accounts, the plan and the term list need them after the session is closed
    @Query("""
            select i from PlannedItem i left join fetch i.category join fetch i.account left join fetch i.targetAccount
            where i.owner = :owner order by i.name, i.validFrom
            """)
    List<PlannedItem> findAllOf(User owner);

    Optional<PlannedItem> findByIdAndOwner(Long id, User owner);

    List<PlannedItem> findByItemKeyAndOwner(UUID itemKey, User owner);

    /** Locks all versions of an item, always in the same order. */
    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @Query("select i from PlannedItem i where i.itemKey = :itemKey and i.owner = :owner order by i.id")
    List<PlannedItem> lockVersions(UUID itemKey, User owner);

    boolean existsByCategoryId(Long categoryId);

    /** R24: the smallest amount per category, as rows [category id, min(amount)]. */
    @Query("""
            select i.category.id, min(i.amount) from PlannedItem i
            where i.owner = :owner and i.category is not null group by i.category.id
            """)
    List<Object[]> findMinAmountPerCategory(User owner);

    boolean existsByAccountId(Long accountId);

    @Query("select min(i.validFrom) from PlannedItem i where i.owner = :owner")
    java.time.LocalDate findMinValidFrom(User owner);

    @Modifying
    @Query("delete from PlannedItem i where i.importBatch = :batch")
    void deleteByImportBatch(io.github.mirco104.budget.importer.ImportBatch batch);

    @Query("select distinct i.savingGoal.id from PlannedItem i where i.importBatch = :batch and i.savingGoal is not null")
    List<Long> findGoalsByImportBatch(io.github.mirco104.budget.importer.ImportBatch batch);

    @Query("select i.itemKey from PlannedItem i where i.importBatch = :batch")
    List<UUID> findKeysByImportBatch(io.github.mirco104.budget.importer.ImportBatch batch);

    @Modifying
    @Query("delete from PlannedItem i where i.owner = :owner")
    void deleteByOwner(User owner);

    // Ticket #139: the items of an account and the reserve pots linked to it move to another account
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update PlannedItem i set i.account = :target where i.account = :source")
    void moveAccount(
            io.github.mirco104.budget.bankaccount.BankAccount source,
            io.github.mirco104.budget.bankaccount.BankAccount target);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update PlannedItem i set i.reserveAccount = :target where i.reserveAccount = :source")
    void moveReserveAccount(
            io.github.mirco104.budget.bankaccount.BankAccount source,
            io.github.mirco104.budget.bankaccount.BankAccount target);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update PlannedItem i set i.targetAccount = :target where i.targetAccount = :source")
    void moveTargetAccount(
            io.github.mirco104.budget.bankaccount.BankAccount source,
            io.github.mirco104.budget.bankaccount.BankAccount target);

    /** R69: after a merge the source of a saving item may be its target; then the money does not move. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update PlannedItem i set i.targetAccount = null where i.targetAccount = :account and i.account = :account")
    void clearTargetOnItself(io.github.mirco104.budget.bankaccount.BankAccount account);

    /** R69: deleting an account leaves the saving items that went to it without target. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update PlannedItem i set i.targetAccount = null where i.targetAccount = :account")
    void clearTargetAccount(io.github.mirco104.budget.bankaccount.BankAccount account);

    /** Deleting an account leaves the reserves linked to it without account (P8). */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update PlannedItem i set i.reserveAccount = null where i.reserveAccount = :account")
    void clearReserveAccount(io.github.mirco104.budget.bankaccount.BankAccount account);
}
