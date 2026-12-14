package io.github.mirco104.budget.transaction;

import io.github.mirco104.budget.plan.TermRef;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Used for create and update. The sign of the amount decides: positive is income, negative is expense (R11).
 * An amount of 0 is rejected by TransactionService.
 */
public record TransactionRequest(
        @NotNull(message = "Der Betrag ist Pflicht.")
        @Digits(integer = 10, fraction = 2, message = "Der Betrag darf höchstens 2 Nachkommastellen haben.")
        BigDecimal amount,

        @NotBlank(message = "Die Beschreibung ist Pflicht.")
        @Size(max = 100, message = "Die Beschreibung darf höchstens 100 Zeichen lang sein.")
        String description,

        @NotNull(message = "Das Datum ist Pflicht.")
        LocalDate date,

        // Required unless transfer is true, then it must be missing (R27); checked by TransactionService
        Long categoryId,

        // R26: optional, the default account without it
        Long accountId,

        // R27: optional, false without it
        Boolean transfer,



        // P5: optional, the term of a planned item this booking fulfils (only when it is created)
        @Valid
        TermRef replaces,

        // P8: optional, "aus Rücklage bezahlen": the item key of a rare planned item whose reserve pot pays
        java.util.UUID reserveItemKey,

        // P8: optional, "aus Ersparnissen bezahlen": the saving goal that pays
        Long savingGoalId,

        // P1: optional, the kind Sparen: a transfer to a savings or depot account, without category
        Boolean saving,

        // 27f3: optional for a transfer or Sparen: the target account; then both bookings are made (amount leaves
        // accountId and arrives on targetAccountId)
        Long targetAccountId,

        // 27f4 (decision 60): optional, true takes an expense that fulfils the term of a rare item out of its reserve;
        // it then counts fully in the budget
        Boolean noReserve,

        // R48: optional for a transfer, the pot it takes money out of and the pot it puts money into: "R:<item key>"
        // for the reserve of a rare item, "G:<id>" for a saving goal
        @Size(max = 40)
        String potFrom,

        @Size(max = 40)
        String potTo,

        // E31: optional with saving: true is Entsparen, false Sparen; without it the accounts decide (R49)
        Boolean withdrawal) {
}
