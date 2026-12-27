package io.github.mirco104.budget.account;

import io.github.mirco104.budget.user.WealthLevel;
import jakarta.validation.constraints.NotNull;

/** R71: how precisely the user follows the wealth. */
public record ChangeWealthLevelRequest(@NotNull(message = "Die Genauigkeit ist Pflicht.") WealthLevel level) {
}
