package io.github.mirco104.budget.plan;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;

/**
 * Create or change a planned item (section 19.4). The amount is the real amount per payment with its sign (R11); for a
 * saving item the sign is ignored. rhythmUnit null means "ohne festen Termin", then rhythmCount and anchorDate are
 * ignored. entryMode null takes the default of the group (decision 51). validFrom is the month from which the item or
 * the change applies.
 */
public record PlannedItemRequest(
        @NotBlank(message = "Der Name ist Pflicht.")
        @Size(max = 100, message = "Der Name darf höchstens 100 Zeichen lang sein.")
        String name,
        @NotNull(message = "Der Betrag ist Pflicht.")
        @Digits(integer = 10, fraction = 2, message = "Der Betrag darf höchstens 2 Nachkommastellen haben.")
        BigDecimal amount,
        Boolean saving,
        Long categoryId,
        Long accountId,
        RhythmUnit rhythmUnit,
        @Min(value = 1, message = "Die Anzahl muss mindestens 1 sein.")
        @Max(value = 52, message = "Die Anzahl darf höchstens 52 sein.")
        Integer rhythmCount,
        LocalDate anchorDate,
        EntryMode entryMode,
        Boolean workdaysOnly,
        @NotNull(message = "„Gilt ab“ ist Pflicht.")
        YearMonth validFrom,
        // R98: the saving goal of a saving item on its target account, optional
        Long savingGoalId,
        // R69: the savings or depot account a saving item goes to ("Auf Konto"); null for "nicht in der App"
        Long targetAccountId) {

    /** The version of an item as a request from the month on. */
    public static PlannedItemRequest of(PlannedItem item, YearMonth month) {
        return new PlannedItemRequest(item.getName(), item.getAmount(), item.isSaving(),
                item.getCategory() == null ? null : item.getCategory().getId(), item.getAccount().getId(),
                item.getRhythmUnit(), item.getRhythmCount(), item.getAnchorDate(), item.getEntryMode(),
                item.isWorkdaysOnly(), month, item.activeGoal() == null ? null : item.activeGoal().getId(),
                item.getTargetAccount() == null ? null : item.getTargetAccount().getId());
    }

    /** The same values with another amount. */
    public PlannedItemRequest withAmount(BigDecimal newAmount) {
        return new PlannedItemRequest(name, newAmount, saving, categoryId, accountId, rhythmUnit, rhythmCount, anchorDate,
                entryMode, workdaysOnly, validFrom, savingGoalId, targetAccountId);
    }

    /** The same values without a saving goal. */
    PlannedItemRequest withoutGoal() {
        return new PlannedItemRequest(name, amount, saving, categoryId, accountId, rhythmUnit, rhythmCount, anchorDate,
                entryMode, workdaysOnly, validFrom, null, targetAccountId);
    }
}
