package io.github.mirco104.budget.transaction;

import io.github.mirco104.budget.bankaccount.AccountRole;
import io.github.mirco104.budget.bankaccount.BankAccount;
import io.github.mirco104.budget.category.Category;
import io.github.mirco104.budget.importer.ImportBatch;
import io.github.mirco104.budget.user.User;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.LocalDate;

// "transaction" is an SQL keyword
@Entity
@Table(name = "transactions")
public class Transaction {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal amount;

    @Column(nullable = false, length = 100)
    private String description;

    // "date" is an SQL keyword
    @Column(name = "booking_date", nullable = false)
    private LocalDate date;

    // R27: null exactly for a transfer between own accounts
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "category_id")
    private Category category;

    @Column(nullable = false)
    private boolean transfer;

    // 27f3: the other side of a transfer booked with source and target account
    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "transfer_peer_id")
    private Transaction transferPeer;

    // Ticket #238: the counterpart of an imported transfer, for display only; each side stays on its own
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "transfer_counterpart_id")
    private Transaction transferCounterpart;

    // P1: a transfer to a savings or depot account, the kind Sparen
    @Column(nullable = false)
    private boolean saving;

    // E31: the chosen direction of Sparen, true = Entsparen; null follows the accounts (R49)
    @Column(name = "saving_withdrawal")
    private Boolean savingWithdrawal;

    // P6: entered by the app from the plan ("automatisch")
    @Column(nullable = false)
    private boolean auto;

    // P8: paid explicitly from the reserve pot of the rare item with this key, or from a saving goal
    private java.util.UUID reserveItemKey;

    // 27f4 (decision 60): the user took the booking out of the reserve whose term it fulfils
    @Column(name = "no_reserve", nullable = false)
    private boolean noReserve;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "saving_goal_id")
    private io.github.mirco104.budget.goal.SavingGoal savingGoal;

    // R48: the pots a transfer takes money out of and puts money into, on its carrying booking (section 27.2)
    private java.util.UUID potFromItemKey;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "pot_from_goal_id")
    private io.github.mirco104.budget.goal.SavingGoal potFromGoal;

    private java.util.UUID potToItemKey;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "pot_to_goal_id")
    private io.github.mirco104.budget.goal.SavingGoal potToGoal;

    // R53: the expense a silent transfer out of a reserve belongs to
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "pot_source_id")
    private Transaction potSource;

    // R30: set for a transaction from an import; the fingerprint keeps a row from being imported twice
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "import_batch_id")
    private ImportBatch importBatch;

    @Column(length = 64)
    private String fingerprint;

    // R29: the counterparty and the bank's category from the import, for the category suggestion
    @Column(length = 100)
    private String counterparty;

    // Ticket #238: the IBAN of the other side from the import
    @Column(name = "counterparty_iban", length = 34)
    private String counterpartyIban;

    @Column(name = "bank_category", length = 100)
    private String bankCategory;

    // US34: the import that made this stored transaction the counterpart of a transfer (R27), and its category before
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "transfer_batch_id")
    private ImportBatch transferBatch;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "category_before_transfer_id")
    private Category categoryBeforeTransfer;

    // R26: every transaction is booked on one bank account of its owner
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "account_id", nullable = false)
    private BankAccount account;

    // R15: every transaction belongs to one user
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "owner_id", nullable = false)
    private User owner;

    protected Transaction() {
    }

    public Transaction(
            User owner, BigDecimal amount, String description, LocalDate date, Category category, BankAccount account,
            boolean transfer) {
        this.owner = owner;
        update(amount, description, date, category, account, transfer);
    }

    /** R37: a transfer has no category; a booking that is no transfer may have none (an expense without category). */
    public void update(
            BigDecimal amount, String description, LocalDate date, Category category, BankAccount account,
            boolean transfer) {
        this.amount = amount;
        this.description = description;
        this.date = date;
        // R50: a transfer keeps a category only when it counts as Sparen
        this.category = transfer && !saving ? null : category;
        this.transfer = transfer;
        this.account = account;
    }

    // Section 28 (R59, R70): the asset a booking belongs to (income or the money side of a trade) and its units
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "asset_id")
    private io.github.mirco104.budget.wealth.Asset asset;

    @Column(precision = 19, scale = 8)
    private BigDecimal units;

    public io.github.mirco104.budget.wealth.Asset getAsset() {
        return asset;
    }

    public BigDecimal getUnits() {
        return units;
    }

    public void setAsset(io.github.mirco104.budget.wealth.Asset asset, BigDecimal units) {
        this.asset = asset;
        this.units = asset == null ? null : units;
    }

    public Long getId() {
        return id;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public String getDescription() {
        return description;
    }

    public LocalDate getDate() {
        return date;
    }

    public Category getCategory() {
        return category;
    }

    /** R30: remembers the import, the fingerprint of the row, the counterparty and the bank's category. */
    public void markImported(ImportBatch importBatch, String fingerprint, String counterparty, String bankCategory) {
        markImported(importBatch, fingerprint, counterparty, null, bankCategory);
    }

    /** R30, ticket #238: as above, with the IBAN of the other side. */
    public void markImported(ImportBatch importBatch, String fingerprint, String counterparty, String counterpartyIban,
            String bankCategory) {
        this.importBatch = importBatch;
        this.fingerprint = fingerprint;
        this.counterparty = counterparty;
        this.counterpartyIban = counterpartyIban;
        this.bankCategory = bankCategory;
    }

    /**
     * R27: the counterpart of an imported transfer becomes a transfer as well; its category goes, the import remembers
     * it for the undo (US34).
     */
    public void makeTransfer(ImportBatch batch) {
        this.transferBatch = batch;
        this.categoryBeforeTransfer = this.category;
        this.category = null;
        this.transfer = true;
    }

    /** US34: the import that made it a transfer is undone; it gets its category back unless it was changed since. */
    public void undoTransfer() {
        if (transfer && categoryBeforeTransfer != null) {
            this.category = categoryBeforeTransfer;
            this.transfer = false;
        }
        this.transferBatch = null;
        this.categoryBeforeTransfer = null;
        // Ticket #238: its counterpart was a row of that import
        this.transferCounterpart = null;
    }

    public ImportBatch getImportBatch() {
        return importBatch;
    }

    public String getCounterparty() {
        return counterparty;
    }

    public String getBankCategory() {
        return bankCategory;
    }

    /** R27: a transfer between own accounts; it has no category and counts in no calculation. */
    public boolean isTransfer() {
        return transfer;
    }

    /**
     * P1, R59: whether the booking counts in income and expenses: no transfer and no income on a savings or depot
     * account. TransactionRepository.findCountedBetween selects by the same rule.
     */
    public boolean isCounted() {
        return !transfer && (amount.signum() <= 0 || account.getRole() == AccountRole.EVERYDAY);
    }

    public BankAccount getAccount() {
        return account;
    }

    /** P6: a booking the app entered from the plan; a CSV import may replace it. */
    public boolean isAuto() {
        return auto;
    }

    public void markAuto() {
        this.auto = true;
    }

    /** P8: "aus Rücklage / Ersparnissen bezahlen"; both null for a booking from the monthly budget. */
    public void payFrom(java.util.UUID reserveItemKey, io.github.mirco104.budget.goal.SavingGoal savingGoal) {
        this.reserveItemKey = reserveItemKey;
        this.savingGoal = savingGoal;
    }

    /** 27f4: true when the user took the booking out of the reserve whose term it fulfils (decision 60). */
    public boolean isNoReserve() {
        return noReserve;
    }

    public void setNoReserve(boolean noReserve) {
        this.noReserve = noReserve;
    }

    /**
     * 27f4 (decision 60): the reserve that pays this booking: the one chosen explicitly, else the rare item whose term
     * it fulfils (termItemKey, may be null), unless the user took it out; null for a booking from the monthly budget.
     */
    public java.util.UUID reserveOf(java.util.UUID termItemKey) {
        if (reserveItemKey != null) {
            return reserveItemKey;
        }
        return noReserve || savingGoal != null || amount.signum() >= 0 ? null : termItemKey;
    }

    public java.util.UUID getReserveItemKey() {
        return reserveItemKey;
    }

    public io.github.mirco104.budget.goal.SavingGoal getSavingGoal() {
        return savingGoal;
    }

    /** P1: the kind Sparen, a transfer without category that counts as saving. */
    public boolean isSaving() {
        return saving;
    }

    public void markSaving(boolean saving) {
        this.saving = saving && transfer;
        if (!this.saving) {
            this.savingWithdrawal = null;
        }
    }

    /** E31: the chosen direction, true = Entsparen, null when it follows the accounts. */
    public Boolean getSavingWithdrawal() {
        return savingWithdrawal;
    }

    public void setSavingWithdrawal(Boolean withdrawal) {
        this.savingWithdrawal = saving ? withdrawal : null;
    }

    /** R50: a transfer that counts as Sparen may have a category, which only groups it; any other transfer has none. */
    public void setSavingCategory(Category category) {
        this.category = saving ? category : transfer ? null : this.category;
    }

    /** R48: the pots of a transfer; a pot is a reserve (item key) or a saving goal, never both on one side. */
    public void setPots(java.util.UUID fromItemKey, io.github.mirco104.budget.goal.SavingGoal fromGoal,
            java.util.UUID toItemKey, io.github.mirco104.budget.goal.SavingGoal toGoal) {
        this.potFromItemKey = fromItemKey;
        this.potFromGoal = fromGoal;
        this.potToItemKey = toItemKey;
        this.potToGoal = toGoal;
    }

    public java.util.UUID getPotFromItemKey() {
        return potFromItemKey;
    }

    public io.github.mirco104.budget.goal.SavingGoal getPotFromGoal() {
        return potFromGoal;
    }

    public java.util.UUID getPotToItemKey() {
        return potToItemKey;
    }

    public io.github.mirco104.budget.goal.SavingGoal getPotToGoal() {
        return potToGoal;
    }

    public boolean hasPotFrom() {
        return potFromItemKey != null || potFromGoal != null;
    }

    public boolean hasPotTo() {
        return potToItemKey != null || potToGoal != null;
    }

    public Transaction getPotSource() {
        return potSource;
    }

    public void setPotSource(Transaction potSource) {
        this.potSource = potSource;
    }

    /** 27f3: the other side of this outflow on the target account, not saved yet. */
    Transaction inflowOn(BankAccount target) {
        return new Transaction(owner, amount.negate(), description, date, null, target, true);
    }

    /** 27f3: the other side of a transfer pair, null for a single booking. */
    public Transaction getTransferPeer() {
        return transferPeer;
    }

    public void setTransferPeer(Transaction transferPeer) {
        this.transferPeer = transferPeer;
    }

    public String getFingerprint() {
        return fingerprint;
    }

    public String getCounterpartyIban() {
        return counterpartyIban;
    }

    public Transaction getTransferCounterpart() {
        return transferCounterpart;
    }

    /** Ticket #238: points to the counterpart of an imported transfer (display only); null removes the pointer. */
    public void setTransferCounterpart(Transaction transferCounterpart) {
        this.transferCounterpart = transferCounterpart;
    }
}
