package io.github.mirco104.budget.bankaccount;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Decision 130: the name of a bank, trimmed. */
public record BankRequest(
        @NotBlank(message = "Der Name ist Pflicht.")
        @Size(max = 50, message = "Der Name darf höchstens 50 Zeichen haben.")
        String name) {
}
