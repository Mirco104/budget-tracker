package io.github.mirco104.budget.transaction;

import io.github.mirco104.budget.category.Category;
import io.github.mirco104.budget.goal.SavingGoal;
import io.github.mirco104.budget.pot.PotLedger;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/**
 * A booking of the transaction list. Only real bookings appear (P1). A transfer (R27) has no category; auto marks an
 * entry the app made from the plan (P6); fix marks an expense that fulfils a term (P5); imported marks a booking a bank
 * import created, also after it was edited (decision 75).
 */
public record TransactionResponse(
        Long id,
        BigDecimal amount,
        String description,
        LocalDate date,
        Long categoryId,
        String categoryName,
        Long accountId,
        String accountName,
        boolean transfer,
        boolean auto,
        boolean imported,
        boolean fix,
        java.util.UUID reserveItemKey,
        Long savingGoalId,
        boolean saving,
        Long transferPeerId,
        String transferPeerAccountName,
        Counterpart counterpart,
        String counterparty,
        String counterpartyIban,
        BigDecimal savingAmount,
        // R90: what pays an expense and how much of it, without sign; null for one from the monthly budget
        PaidFrom paidFrom,
        // R91: what a transfer is for, null without
        Purpose purpose,
        // Section 28 (R59, R70): the asset the booking belongs to and, for the money side of a trade, its units
        Long assetId,
        String assetName,
        BigDecimal units,
        // P1, R2: whether the booking counts in income and expenses, and the category whose net it belongs to (R32)
        boolean counted,
        Long calculationCategoryId) {

    /**
     * Ticket #238: the other side of a transfer, the pair of 27f3 or the counterpart of an import, so the dialog can
     * open it.
     */
    public record Counterpart(Long id, LocalDate date, BigDecimal amount, String accountName, Long accountId) {

        static Counterpart of(Transaction other) {
            return other == null ? null
                    : new Counterpart(other.getId(), other.getDate(), other.getAmount(), other.getAccount().getName(),
                            other.getAccount().getId());
        }
    }

    public record PaidFrom(PotLedger.PotKind kind, String name, BigDecimal amount) {
    }

    public record Purpose(PotLedger.PotKind kind, String name) {
    }

    /**
     * reserveItemKey and savingGoalId name what pays the booking or what it is for, also when that follows only from the
     * term it fulfils (R90, R91).
     */
    static TransactionResponse from(Transaction transaction, boolean fix, PotLedger ledger) {
        PotLedger.Payment payment = ledger.payment(transaction);
        Transaction carrier = carrier(transaction);
        SavingGoal goal = transaction.isTransfer() ? ledger.goalOf(transaction) : transaction.getSavingGoal();
        if (goal == null && transaction.isTransfer()) {
            goal = carrier.getSavingGoal();
        }
        if (goal != null && goal.isArchived() && carrier.getSavingGoal() == null) {
            // Only a deleted goal of the Sparrate (decision 204)
            goal = null;
        }
        UUID reserve = transaction.isTransfer() ? carrier.getReserveItemKey()
                : payment != null && payment.pot().reserve() != null ? payment.pot().reserve().itemKey() : null;
        Category category = transaction.getCategory();
        return new TransactionResponse(
                transaction.getId(),
                transaction.getAmount(),
                transaction.getDescription(),
                transaction.getDate(),
                category == null ? null : category.getId(),
                // R32: "Parent › Child" for a subcategory
                category == null ? null : category.getPath(),
                transaction.getAccount().getId(),
                transaction.getAccount().getName(),
                transaction.isTransfer(),
                transaction.isAuto(),
                transaction.getImportBatch() != null,
                fix,
                reserve,
                goal == null ? null : goal.getId(),
                transaction.isSaving(),
                transaction.getTransferPeer() == null ? null : transaction.getTransferPeer().getId(),
                transaction.getTransferPeer() == null ? null : transaction.getTransferPeer().getAccount().getName(),
                // Ticket #238: only a transfer shows its other side; without one in the app the name and IBAN of the import
                transaction.isTransfer() ? Counterpart.of(transaction.getTransferPeer() != null
                        ? transaction.getTransferPeer() : transaction.getTransferCounterpart()) : null,
                transaction.isTransfer() ? transaction.getCounterparty() : null,
                transaction.isTransfer() ? transaction.getCounterpartyIban() : null,
                savingAmount(transaction),
                payment == null ? null : new PaidFrom(payment.pot().kind(), payment.pot().name(), payment.amount()),
                purpose(transaction, goal, reserve, ledger),
                transaction.getAsset() == null ? null : transaction.getAsset().getId(),
                transaction.getAsset() == null ? null : transaction.getAsset().getName(),
                transaction.getUnits(),
                transaction.isCounted(),
                category == null ? null : category.getCalculationCategory().getId());
    }

    /** R48: Sparen of a transfer and what it is for are on its carrying booking, the outflow of a pair (section 27.2). */
    static Transaction carrier(Transaction transaction) {
        Transaction peer = transaction.getTransferPeer();
        return peer != null && transaction.getAmount().signum() > 0 ? peer : transaction;
    }

    private static Purpose purpose(Transaction transaction, SavingGoal goal, UUID reserve, PotLedger ledger) {
        if (!transaction.isTransfer()) {
            return null;
        }
        if (goal != null) {
            return new Purpose(PotLedger.PotKind.GOAL, goal.getName());
        }
        PotLedger.Pot pot = reserve == null ? null : ledger.reserve(reserve);
        return pot == null ? null : new Purpose(PotLedger.PotKind.RESERVE, pot.name());
    }

    // R49: the saving amount of the whole transfer, with sign; null when it does not count as Sparen
    private static BigDecimal savingAmount(Transaction transaction) {
        SavingService.Saved saved = SavingService.of(carrier(transaction));
        return saved == null ? null : saved.amount();
    }
}
