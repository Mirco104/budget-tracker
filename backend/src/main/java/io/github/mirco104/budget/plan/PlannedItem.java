package io.github.mirco104.budget.plan;

import io.github.mirco104.budget.bankaccount.AccountRole;
import io.github.mirco104.budget.bankaccount.BankAccount;
import io.github.mirco104.budget.category.Category;
import io.github.mirco104.budget.importer.ImportBatch;
import io.github.mirco104.budget.user.User;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.UUID;

/**
 * One version of a planned item (section 19.3). A change "from month" ends this version in the previous month and
 * creates a new one with the same item key; terms hang on the item key.
 */
@Entity
@Table(name = "planned_items")
public class PlannedItem {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "owner_id", nullable = false)
    private User owner;

    @Column(nullable = false)
    private UUID itemKey;

    @Column(nullable = false, length = 100)
    private String name;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal amount;

    @Column(nullable = false)
    private boolean saving;

    // Null only for a saving item
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "category_id")
    private Category category;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "account_id", nullable = false)
    private BankAccount account;

    // Null for "ohne festen Termin", then rhythmCount and anchorDate are null as well
    @Enumerated(EnumType.STRING)
    @Column(length = 5)
    private RhythmUnit rhythmUnit;

    private Integer rhythmCount;

    private LocalDate anchorDate;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 6)
    private EntryMode entryMode;

    @Column(nullable = false)
    private boolean workdaysOnly;

    // First day of the month from which this version applies
    @Column(nullable = false)
    private LocalDate validFrom;

    // Last day of the last month, null = open-ended
    private LocalDate validTo;

    // P6: terms from this day on are entered automatically; a new version keeps the day of the item
    @Column(nullable = false)
    private LocalDate autoFrom;

    // P8: the savings account of the reserve pot of a rare item; null for a calculated pot
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "reserve_account_id")
    private BankAccount reserveAccount;

    // R52: how the monthly share of a rare expense item is set aside; null takes the default (getReserveMode)
    @jakarta.persistence.Enumerated(jakarta.persistence.EnumType.STRING)
    @jakarta.persistence.Column(name = "reserve_mode")
    private ReserveMode reserveMode;

    // R98: the saving goal of a saving item, null without one
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "saving_goal_id")
    private io.github.mirco104.budget.goal.SavingGoal savingGoal;

    // R69, decision 144: the savings or depot account a saving item goes to ("Auf Konto"), null for "nicht in der App";
    // the column is older than the savings accounts
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "depot_account_id")
    private BankAccount targetAccount;

    // R31: the import that created the item, null for one created by hand
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "import_batch_id")
    private ImportBatch importBatch;

    protected PlannedItem() {
    }

    public PlannedItem(User owner, UUID itemKey, LocalDate autoFrom) {
        this.owner = owner;
        this.itemKey = itemKey;
        this.autoFrom = autoFrom;
    }

    public void update(
            String name, BigDecimal amount, boolean saving, Category category, BankAccount account,
            RhythmUnit rhythmUnit, Integer rhythmCount, LocalDate anchorDate, EntryMode entryMode,
            boolean workdaysOnly, YearMonth validFrom) {
        this.name = name;
        this.amount = amount;
        this.saving = saving;
        this.category = category;
        this.account = account;
        this.rhythmUnit = rhythmUnit;
        this.rhythmCount = rhythmUnit == null ? null : rhythmCount;
        this.anchorDate = rhythmUnit == null ? null : anchorDate;
        this.entryMode = entryMode;
        this.workdaysOnly = workdaysOnly;
        this.validFrom = validFrom.atDay(1);
    }

    /** Ends this version with the given month; null makes it open-ended again. */
    public void endWith(YearMonth month) {
        this.validTo = month == null ? null : month.atEndOfMonth();
    }

    /** R31: the item was created with an import; undoing the import deletes it (US34). */
    public void markImported(ImportBatch batch) {
        this.importBatch = batch;
    }

    /** The data for the calculations; a subcategory counts as its parent (R32). */
    public PlanCalculator.ItemData data() {
        return new PlanCalculator.ItemData(
                id, category == null ? null : category.getCalculationCategory().getId(), amount, saving, rhythmUnit,
                rhythmCount,
                getValidFrom(), getValidTo());
    }

    /** P5: the terms of this version; null for an item without a fixed date. */
    public TermSchedule schedule() {
        return rhythmUnit == null ? null
                : new TermSchedule(rhythmUnit, rhythmCount, anchorDate, getValidFrom(), getValidTo());
    }

    public Long getId() {
        return id;
    }

    public io.github.mirco104.budget.goal.SavingGoal getSavingGoal() {
        return savingGoal;
    }

    /** The saving goal the user sees; null for a deleted one, which only keeps past months as they were (decision 204). */
    public io.github.mirco104.budget.goal.SavingGoal activeGoal() {
        return savingGoal == null || savingGoal.isArchived() ? null : savingGoal;
    }

    public void setSavingGoal(io.github.mirco104.budget.goal.SavingGoal savingGoal) {
        this.savingGoal = savingGoal;
    }

    public LocalDate getAutoFrom() {
        return autoFrom;
    }

    public User getOwner() {
        return owner;
    }

    public UUID getItemKey() {
        return itemKey;
    }

    public String getName() {
        return name;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public boolean isSaving() {
        return saving;
    }

    public Category getCategory() {
        return category;
    }

    public BankAccount getAccount() {
        return account;
    }

    public RhythmUnit getRhythmUnit() {
        return rhythmUnit;
    }

    public Integer getRhythmCount() {
        return rhythmCount;
    }

    public LocalDate getAnchorDate() {
        return anchorDate;
    }

    public EntryMode getEntryMode() {
        return entryMode;
    }

    /** Decision 90: the stage switch from or to stage 1 changes how every version of an item is entered. */
    public void changeEntryMode(EntryMode entryMode) {
        this.entryMode = entryMode;
    }

    /** P5: the day the term is due, with "nur an Werktagen" the next working day. */
    public LocalDate dueDate(LocalDate term) {
        return workdaysOnly ? TermSchedule.nextWorkingDay(term) : term;
    }

    public boolean isWorkdaysOnly() {
        return workdaysOnly;
    }

    public YearMonth getValidFrom() {
        return YearMonth.from(validFrom);
    }

    public YearMonth getValidTo() {
        return validTo == null ? null : YearMonth.from(validTo);
    }

    public BankAccount getReserveAccount() {
        return reserveAccount;
    }

    /** R52: whether the item is a rare expense item, which can have a reserve. */
    public boolean isRareExpense() {
        return rhythmUnit == RhythmUnit.MONTH && rhythmCount != null && rhythmCount > 1 && !saving
                && amount.signum() < 0;
    }

    /** R52: the mode of a rare expense item (default: ACCOUNT with a reserve account, else IN_APP); null for others. */
    public ReserveMode getReserveMode() {
        if (!isRareExpense()) {
            return null;
        }
        if (reserveMode != null) {
            return reserveMode;
        }
        return reserveAccount != null ? ReserveMode.ACCOUNT : ReserveMode.IN_APP;
    }

    /** The account the money of the reserve lies on. */
    public BankAccount reserveLocation() {
        return getReserveMode() == ReserveMode.ACCOUNT && reserveAccount != null ? reserveAccount : account;
    }

    public void setReserveMode(ReserveMode reserveMode) {
        this.reserveMode = reserveMode;
    }

    /** Null as well when the account became an everyday account later: saving no longer goes there (decision 144). */
    public BankAccount getTargetAccount() {
        return targetAccount == null || targetAccount.getRole() == AccountRole.EVERYDAY ? null : targetAccount;
    }

    /**
     * R69: where the transfer of a term arrives: the target account of a saving item, null without one or on its own
     * account. An archived account takes no bookings any more.
     */
    public BankAccount transferTarget() {
        BankAccount target = getTargetAccount();
        return !isSaving() || target == null || target.isArchived() || target.getId().equals(account.getId()) ? null
                : target;
    }

    /** R80: the target account when it is a depot, null for a savings account or without one. */
    public BankAccount targetDepot() {
        return isDepot(targetAccount) ? targetAccount : null;
    }

    /** R79: the depot of a savings plan (its target, else without a target its own account), null without one. */
    public BankAccount planDepot() {
        return getTargetAccount() != null ? targetDepot() : isDepot(account) ? account : null;
    }

    /**
     * R80: whether the money goes to an account that is no depot; then there is nothing to buy, whatever the split.
     * Also when that account became an everyday account later: a split at rest must not come back for past terms.
     */
    public boolean setsAside() {
        return targetAccount != null && !isDepot(targetAccount);
    }

    private static boolean isDepot(BankAccount account) {
        return account != null && account.getRole() == AccountRole.DEPOT;
    }

    public void setTargetAccount(BankAccount targetAccount) {
        this.targetAccount = targetAccount;
    }

    /** R52: the reserve account and mode of the version before. */
    public void copyReserveFrom(PlannedItem before) {
        this.reserveAccount = before.reserveAccount;
        this.reserveMode = before.reserveMode;
    }

    public void setReserveAccount(BankAccount reserveAccount) {
        this.reserveAccount = reserveAccount;
    }
}
