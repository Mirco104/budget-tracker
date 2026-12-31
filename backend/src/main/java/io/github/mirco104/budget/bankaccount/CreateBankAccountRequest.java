package io.github.mirco104.budget.bankaccount;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** US30: the name is trimmed; the IBAN is optional and stored without spaces in upper case (R26). */
public record CreateBankAccountRequest(
        @NotBlank(message = "Der Name ist Pflicht.")
        @Size(max = 50, message = "Der Name darf höchstens 50 Zeichen haben.")
        String name,

        @Size(max = 50, message = "Die IBAN ist zu lang.")
        String iban,

        // 27f3: optional, Alltag without it
        AccountRole role,

        // Decision 130: optional, one of the user's banks
        Long bankId,

        // Decision 130: the name of a bank to create with the account, wins over bankId; an existing one is taken
        @Size(max = 50, message = "Der Name der Bank darf höchstens 50 Zeichen haben.")
        String newBank,

        // R113: optional, null goes by the kind of the account
        AccountIcon icon) {
}
