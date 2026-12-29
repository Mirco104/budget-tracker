package io.github.mirco104.budget.transaction;

import io.github.mirco104.budget.category.Category;
import java.math.BigDecimal;
import java.time.LocalDate;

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
        String potFrom,
        String potTo,
        BigDecimal savingAmount,
        Long potSourceId,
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

    public static TransactionResponse from(Transaction transaction, boolean fix) {
        return from(transaction, fix, null);
    }

    /**
     * 27f4 (decision 60): reserveItemKey is the reserve that pays the booking, also when it only fulfils the term of
     * the rare item (termItemKey), so the dialog shows the tick.
     */
    public static TransactionResponse from(Transaction transaction, boolean fix, java.util.UUID termItemKey) {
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
                transaction.reserveOf(termItemKey),
                transaction.getSavingGoal() == null ? null : transaction.getSavingGoal().getId(),
                transaction.isSaving(),
                transaction.getTransferPeer() == null ? null : transaction.getTransferPeer().getId(),
                transaction.getTransferPeer() == null ? null : transaction.getTransferPeer().getAccount().getName(),
                // Ticket #238: only a transfer shows its other side; without one in the app the name and IBAN of the import
                transaction.isTransfer() ? Counterpart.of(transaction.getTransferPeer() != null
                        ? transaction.getTransferPeer() : transaction.getTransferCounterpart()) : null,
                transaction.isTransfer() ? transaction.getCounterparty() : null,
                transaction.isTransfer() ? transaction.getCounterpartyIban() : null,
                potFrom(carrier(transaction)),
                potTo(carrier(transaction)),
                savingAmount(transaction),
                transaction.getPotSource() == null ? null : transaction.getPotSource().getId(),
                transaction.getAsset() == null ? null : transaction.getAsset().getId(),
                transaction.getAsset() == null ? null : transaction.getAsset().getName(),
                transaction.getUnits(),
                transaction.isCounted(),
                category == null ? null : category.getCalculationCategory().getId());
    }

    /** R48: the pots and Sparen of a transfer are on its carrying booking, the outflow of a pair (section 27.2). */
    static Transaction carrier(Transaction transaction) {
        Transaction peer = transaction.getTransferPeer();
        return peer != null && transaction.getAmount().signum() > 0 ? peer : transaction;
    }

    /** "R:<item key>" or "G:<id>", null without a pot. */
    static String potFrom(Transaction t) {
        return t.getPotFromItemKey() != null ? "R:" + t.getPotFromItemKey()
                : t.getPotFromGoal() != null ? "G:" + t.getPotFromGoal().getId() : null;
    }

    static String potTo(Transaction t) {
        return t.getPotToItemKey() != null ? "R:" + t.getPotToItemKey()
                : t.getPotToGoal() != null ? "G:" + t.getPotToGoal().getId() : null;
    }

    // R49: the saving amount of the whole transfer, with sign; null when it does not count as Sparen
    private static BigDecimal savingAmount(Transaction transaction) {
        SavingService.Saved saved = SavingService.of(carrier(transaction));
        return saved == null ? null : saved.amount();
    }
}
