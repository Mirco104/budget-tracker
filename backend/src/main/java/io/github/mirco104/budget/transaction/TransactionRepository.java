package io.github.mirco104.budget.transaction;

import io.github.mirco104.budget.bankaccount.AccountBalance;
import io.github.mirco104.budget.bankaccount.BankAccount;
import io.github.mirco104.budget.user.User;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

/** Every query is scoped to the owner (R15). */
public interface TransactionRepository extends JpaRepository<Transaction, Long> {

    // Ticket #136: the bookings of a multiple selection, only the user's own (R15)
    List<Transaction> findByIdInAndOwner(java.util.Collection<Long> ids, User owner);


    @EntityGraph(attributePaths = {"category", "account"})
    List<Transaction> findByOwnerAndDateBetweenOrderByDateDescIdDesc(User owner, LocalDate from, LocalDate to);

    /**
     * R27: the transactions of the period without transfers, for every calculation. 27f4 (decision 60, P1): from every
     * account; the role of an account only decides whether a transfer is Sparen. R59 (section 28, F1): income on a
     * savings or depot account stays set aside and is no income, also in past months. Transaction.isCounted is the same rule for one booking.
     */
    @EntityGraph(attributePaths = {"category", "account"})
    @Query("""
            select t from Transaction t
            where t.owner = :owner and t.transfer = false and t.date between :from and :to
              and (t.amount <= 0 or t.account.role = io.github.mirco104.budget.bankaccount.AccountRole.EVERYDAY)
            order by t.date desc, t.id desc
            """)
    List<Transaction> findCountedBetween(User owner, LocalDate from, LocalDate to);

    /** R27: all transactions of the period without transfers, from every account (for the import, R30). */
    @EntityGraph(attributePaths = {"category", "account"})
    @Query("""
            select t from Transaction t
            where t.owner = :owner and t.transfer = false and t.date between :from and :to
            order by t.date desc, t.id desc
            """)
    List<Transaction> findNonTransfersBetween(User owner, LocalDate from, LocalDate to);

    /**
     * R59: the income per asset and account as rows [asset id, account id, account role, account name, sum]
     * ("Erträge", decision 127).
     */
    @Query("""
            select t.asset.id, t.account.id, t.account.role, t.account.name, sum(t.amount) from Transaction t
            where t.owner = :owner and t.asset is not null and t.transfer = false and t.amount > 0
            group by t.asset.id, t.account.id, t.account.role, t.account.name
            """)
    List<Object[]> sumIncomePerAsset(User owner);

    /** R67: income of the period on savings and depot accounts or assigned to an asset (R59). */
    @Query("""
            select t from Transaction t
            where t.owner = :owner and t.transfer = false and t.amount > 0 and t.date between :from and :to
              and (t.asset is not null or t.account.role <> io.github.mirco104.budget.bankaccount.AccountRole.EVERYDAY)
            """)
    List<Transaction> findWealthIncomeBetween(User owner, LocalDate from, LocalDate to);

    /** R62: the income bookings that belong to an asset in the period (paid out, they count as gain). */
    @Query("""
            select t from Transaction t
            where t.owner = :owner and t.asset is not null and t.transfer = false and t.amount > 0
              and t.date between :from and :to
            """)
    List<Transaction> findAssetIncomeBetween(User owner, LocalDate from, LocalDate to);

    /** R70: the bookings on the accounts in the period, for the money side of a trade. */
    @Query("""
            select t from Transaction t
            where t.owner = :owner and t.account.id in :accountIds and t.date between :from and :to
            """)
    List<Transaction> findOnAccountsBetween(User owner, java.util.Collection<Long> accountIds, LocalDate from, LocalDate to);

    /** R49: the bookings that count as Sparen in the period, on every account; SavingService picks the carrying side. */
    @EntityGraph(attributePaths = {"account", "category", "transferPeer", "transferPeer.account",
            "transferCounterpart", "transferCounterpart.account"})
    @Query("""
            select t from Transaction t
            where t.owner = :owner and t.saving = true and t.date between :from and :to
            order by t.date, t.id
            """)
    List<Transaction> findSavingBetween(User owner, LocalDate from, LocalDate to);

    /** P11: only what a balance needs of every booking, because loading ten thousand bookings whole takes long. */
    @Query("""
            select t.account.id, t.date, t.amount, t.entryOrder, t.importBatch.id, t.id from Transaction t
            where t.owner = :owner
            """)
    List<Object[]> findBalanceRows(User owner);

    /** P11: the entries of all bookings by account. */
    default Map<Long, List<AccountBalance.Entry>> findBalanceEntries(User owner) {
        return findBalanceRows(owner).stream().collect(Collectors.groupingBy(row -> (Long) row[0],
                Collectors.mapping(row -> Transaction.balanceEntry((LocalDate) row[1], (BigDecimal) row[2], (Long) row[3],
                        row[4] != null, (Long) row[5]), Collectors.toList())));
    }

    /** P11: every booking of the user with its account, transfers included. */
    @EntityGraph(attributePaths = "account")
    @Query("select t from Transaction t where t.owner = :owner")
    List<Transaction> findAllWithAccount(User owner);

    /** R27: the transfers of the period, for the counterparts of an import. */
    @EntityGraph(attributePaths = {"account"})
    @Query("""
            select t from Transaction t
            where t.owner = :owner and t.transfer = true and t.date between :from and :to
            order by t.date, t.id
            """)
    List<Transaction> findTransfersBetween(User owner, LocalDate from, LocalDate to);

    /**
     * 27f3: the other side of a saved transfer: the amount of the outflow arrives on the target account. The one way to
     * create a pair, for the booking dialog and for the terms of a saving item with a target account (R69).
     */
    default Transaction saveInflow(Transaction outflow, io.github.mirco104.budget.bankaccount.BankAccount target) {
        Transaction inflow = save(outflow.inflowOn(target));
        outflow.setTransferPeer(inflow);
        inflow.setTransferPeer(outflow);
        return inflow;
    }

    /** 27f3: deletes a booking, and with it the other side of its pair (foreign key: unlinked first). */
    default void deleteWithPeer(Transaction transaction) {
        Transaction peer = transaction.getTransferPeer();
        if (peer != null) {
            transaction.setTransferPeer(null);
            peer.setTransferPeer(null);
            flush();
            delete(peer);
        }
        delete(transaction);
    }

    /** US34: the other sides the app booked for rows of the import (R69); they go with it. */
    @Query("select t.transferPeer from Transaction t where t.importBatch = :batch and t.transferPeer.importBatch is null")
    List<Transaction> findOwnPeersOf(io.github.mirco104.budget.importer.ImportBatch batch);

    /** R29: every transaction of the user with a category, for the category suggestion. */
    @EntityGraph(attributePaths = "category")
    List<Transaction> findByOwnerAndTransferFalse(User owner);

    Optional<Transaction> findByIdAndOwner(Long id, User owner);

    /** R30: which of the fingerprints the user has imported already. */
    @Query("select t.fingerprint from Transaction t where t.owner = :owner and t.fingerprint in :fingerprints")
    List<String> findImportedFingerprints(User owner, java.util.Collection<String> fingerprints);

    /** US34: the stored transactions the import made counterparts of a transfer (R27). */
    List<Transaction> findByTransferBatch(io.github.mirco104.budget.importer.ImportBatch batch);

    boolean existsByCategoryBeforeTransferId(Long categoryId);

    /** Ticket #238: the bookings that point to this one as the counterpart of a transfer. */
    List<Transaction> findByTransferCounterpart(Transaction transferCounterpart);

    /** US34: undoing an import. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from Transaction t where t.importBatch = :batch")
    void deleteByImportBatch(io.github.mirco104.budget.importer.ImportBatch batch);

    /** R111: whether the money of a transfer arrived on the account already, as a booking without its other side. */
    @Query("""
            select count(t) > 0 from Transaction t
            where t.account = :account and t.amount = :amount and t.date between :from and :to
              and t.transferPeer is null and t.transferCounterpart is null
            """)
    boolean existsUnpaired(BankAccount account, BigDecimal amount, LocalDate from, LocalDate to);

    /** R109: the last booking the user entered, 0 without one; a balance entered now contains the bookings up to it. */
    @Query("select coalesce(max(t.id), 0) from Transaction t where t.owner = :owner")
    long findLastId(User owner);

    /** 27f4: the first day of any booking of the user, transfers included; null without one. */
    @Query("select min(t.date) from Transaction t where t.owner = :owner")
    LocalDate findFirstBookingDate(User owner);

    /** 27f4: the last day of any booking of the user, transfers included; null without one. */
    @Query("select max(t.date) from Transaction t where t.owner = :owner")
    LocalDate findLastBookingDate(User owner);

    /** Date of the earliest transaction that is no transfer (R27), null without one. */
    @Query("select min(t.date) from Transaction t where t.owner = :owner and t.transfer = false")
    LocalDate findMinDate(User owner);

    boolean existsByCategoryId(Long categoryId);

    boolean existsByAccountId(Long accountId);

    boolean existsBySavingGoalId(Long savingGoalId);

    /** R88 to R91: every booking that is paid from a saving goal or reserve, is for one or counts as Sparen. */
    @EntityGraph(attributePaths = {"account", "savingGoal", "transferPeer", "transferPeer.account",
            "transferCounterpart", "transferCounterpart.account"})
    @Query("""
            select t from Transaction t
            where t.owner = :owner and (t.saving = true or t.savingGoal is not null or t.reserveItemKey is not null)
            """)
    List<Transaction> findForPots(User owner);

    /** R24: the smallest amount per category, as rows [category id, min(amount)]. */
    @Query("""
            select t.category.id, min(t.amount) from Transaction t
            where t.owner = :owner and t.transfer = false group by t.category.id
            """)
    List<Object[]> findMinAmountPerCategory(User owner);

    /** US16: all transactions of the user, for the export. */
    @EntityGraph(attributePaths = {"category", "account", "transferPeer", "transferPeer.account", "savingGoal", "asset"})
    List<Transaction> findByOwnerOrderByDateAscIdAsc(User owner);

    /**
     * US16: before deleting a user the links to other bookings and to the assets go; H2 checks a foreign key row by row,
     * so it would refuse to delete one side of a transfer first.
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update Transaction t set t.transferPeer = null, t.transferCounterpart = null, t.asset = null, t.units = null
            where t.owner = :owner
            """)
    void unlinkAll(User owner);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from Transaction t where t.owner = :owner")
    void deleteByOwner(User owner);

    // Ticket #139: the transfer bookings on one account whose other side lies on the other account
    @Query("select t.id from Transaction t where t.account = :one and t.transferPeer.account = :other")
    List<Long> findTransferIdsBetween(
            io.github.mirco104.budget.bankaccount.BankAccount one,
            io.github.mirco104.budget.bankaccount.BankAccount other);

    // Ticket #139: the pairs go together; the link between both sides is undone first (foreign key)
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update Transaction t set t.transferPeer = null where t.id in :ids")
    void unpair(java.util.Collection<Long> ids);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from Transaction t where t.id in :ids")
    void deleteByIds(java.util.Collection<Long> ids);

    // Ticket #139: every booking of an account moves to another one
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update Transaction t set t.account = :target where t.account = :source")
    int moveAccount(
            io.github.mirco104.budget.bankaccount.BankAccount source,
            io.github.mirco104.budget.bankaccount.BankAccount target);

}
