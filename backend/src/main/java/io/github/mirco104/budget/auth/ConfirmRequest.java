package io.github.mirco104.budget.auth;

import jakarta.validation.constraints.NotBlank;

/** US45: the password that confirms a session from a device token. */
public record ConfirmRequest(@NotBlank(message = "Das Passwort ist Pflicht.") String password) {

    // Keeps the password out of logs
    @Override
    public String toString() {
        return "ConfirmRequest[]";
    }
}
