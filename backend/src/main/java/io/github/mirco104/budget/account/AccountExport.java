package io.github.mirco104.budget.account;

import io.github.mirco104.budget.bankaccount.AccountIcon;
import io.github.mirco104.budget.bankaccount.AccountRole;
import io.github.mirco104.budget.bankaccount.LowerLimitMode;
import io.github.mirco104.budget.importer.BankProfile;
import io.github.mirco104.budget.plan.EntryMode;
import io.github.mirco104.budget.plan.ReserveMode;
import io.github.mirco104.budget.plan.RhythmUnit;
import io.github.mirco104.budget.pot.PotAdjustment;
import io.github.mirco104.budget.user.Role;
import io.github.mirco104.budget.user.WealthLevel;
import io.github.mirco104.budget.wealth.WealthExport;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.UUID;

/**
 * US16: all data of the signed-in user as JSON (decision 230). No ids of other users and nothing that signs in: no
 * password hash, no keys and no tokens. ExportAndDeleteTest fails when a new table is missing here.
 */
public record AccountExport(
        Instant exportedAt,
        Account account,
        List<BankExport> banks,
        List<BankAccountExport> bankAccounts,
        List<CategoryExport> categories,
        List<TransactionExport> transactions,
        List<PlannedItemExport> plannedItems,
        List<SavingGoalExport> savingGoals,
        List<ReserveAdjustmentExport> reserveAdjustments,
        List<MonthClosingExport> monthClosings,
        List<ImportExport> imports,
        WealthExport wealth,
        List<SignInExport> passkeys,
        List<SignInExport> devices,
        List<InvitationExport> invitations,
        List<NotificationExport> dismissedNotifications) {

    public record Account(String email, String displayName, Role role, Instant createdAt, Instant lastLoginAt,
            int stage, LocalDate autoEntriesFrom, WealthLevel wealthLevel) {
    }

    /** sources are the accounts of bank files that land here; balances are those from the bank, by date (P11). */
    public record BankExport(String name, String shortName, int color) {
    }

    public record BankAccountExport(String name, String iban, AccountRole role, String bank, AccountIcon icon, boolean defaultAccount,
            boolean archived, LowerLimitMode lowerLimitMode, BigDecimal lowerLimit, List<String> sources,
            List<BalanceExport> balances) {
    }

    public record BalanceExport(LocalDate date, BigDecimal amount) {
    }

    /** R32: parent is the name of the parent category, null for a top-level category. */
    public record CategoryExport(String name, String parent, String icon, boolean archived) {
    }

    /** reserve is the itemKey of the planned item whose reserve is chosen; asset is the one of an income (R59). */
    public record TransactionExport(
            LocalDate date, BigDecimal amount, String description, String category, String account,
            boolean transfer, String transferAccount, boolean saving, Boolean savingWithdrawal, boolean auto,
            String savingGoal, UUID reserve, boolean noReserve, BigDecimal potPaid, String counterparty,
            String counterpartyIban, String bankCategory, String asset, BigDecimal units) {
    }

    /** One version of a planned item with the handled terms of the item (section 19.3). */
    public record PlannedItemExport(
            UUID itemKey, String name, BigDecimal amount, boolean saving, String category, String account,
            String targetAccount, String savingGoal, ReserveMode reserveMode, String reserveAccount,
            RhythmUnit rhythmUnit, Integer rhythmCount, LocalDate anchorDate, EntryMode entryMode,
            boolean workdaysOnly, YearMonth validFrom, YearMonth validTo, List<TermExport> terms) {
    }

    public record TermExport(LocalDate date, boolean linked, boolean skipped) {
    }

    /** R98, R99: a saving goal with its opening stand and the changes that are no booking, with sign. */
    public record SavingGoalExport(String name, BigDecimal targetAmount, LocalDate targetDate, String account,
            boolean archived, List<AdjustmentExport> adjustments) {
    }

    /** amount is null while a stand of before section 30 waits for its take-over (R97); then stand has it. */
    public record AdjustmentExport(LocalDate date, PotAdjustment.Kind kind, BigDecimal amount, BigDecimal stand) {
    }

    /** R97: a change of the reserve of a planned item that is no booking. */
    public record ReserveAdjustmentExport(UUID itemKey, AdjustmentExport adjustment) {
    }

    /** R99: what an earlier month brought to a saving goal. */
    public record MonthClosingExport(YearMonth month, BigDecimal amount, String savingGoal) {
    }

    public record ImportExport(BankProfile profile, Instant createdAt, LocalDate firstDate, LocalDate lastDate, int count) {
    }

    /** A passkey or a device that stays signed in, without its keys. */
    public record SignInExport(String name, Instant createdAt, Instant lastUsedAt) {
    }

    public record InvitationExport(Instant expiresAt, Instant usedAt) {
    }

    public record NotificationExport(String key, String value) {
    }
}
