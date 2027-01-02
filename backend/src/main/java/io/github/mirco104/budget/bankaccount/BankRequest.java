package io.github.mirco104.budget.bankaccount;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Decision 130, R112: the name of a bank, trimmed; an empty short name goes by the name. Without a short name or color it stays. */
public record BankRequest(
        @NotBlank(message = "Der Name ist Pflicht.")
        @Size(max = 50, message = "Der Name darf höchstens 50 Zeichen haben.")
        String name,

        @Size(max = 3, message = "Das Kürzel darf höchstens 3 Zeichen haben.")
        String shortName,

        @Min(value = 0, message = "Diese Farbe gibt es nicht.")
        @Max(value = BankMark.COLORS - 1, message = "Diese Farbe gibt es nicht.")
        Integer color) {
}
