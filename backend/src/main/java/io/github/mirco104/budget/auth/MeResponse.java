package io.github.mirco104.budget.auth;

import io.github.mirco104.budget.user.Role;
import io.github.mirco104.budget.user.User;
import io.github.mirco104.budget.user.WealthLevel;

/**
 * The signed-in user (GET /api/auth/me), with the Ist stage (R35), the precision of the wealth (R71) and whether the
 * setup of the budget (US40) and of the wealth (R85) is done.
 */
public record MeResponse(Long id, String email, String displayName, Role role, int istStage, boolean setupDone,
        WealthLevel wealthLevel, boolean wealthSetupDone) {

    public static MeResponse from(User user) {
        return new MeResponse(
                user.getId(), user.getEmail(), user.getDisplayName(), user.getRole(), user.getIstStage(),
                user.isSetupDone(), user.getWealthLevel(), user.isWealthSetupDone());
    }
}
