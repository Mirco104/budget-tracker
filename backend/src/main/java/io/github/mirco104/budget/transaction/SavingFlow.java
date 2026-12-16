package io.github.mirco104.budget.transaction;

import io.github.mirco104.budget.bankaccount.AccountRole;
import java.math.BigDecimal;

/**
 * R49: whether a transfer counts as Sparen and with which sign. Money is set aside on a savings or depot account and in
 * a pot (R51), available on an everyday account outside a pot; "nicht in der App" is neither. No Spring dependencies.
 */
public final class SavingFlow {

    /** One side of a transfer. */
    public enum Side {
        AVAILABLE, SET_ASIDE, OUTSIDE
    }

    private SavingFlow() {
    }

    /** The side of an account with or without a pot; a null role is an account not kept in the app. */
    public static Side side(AccountRole role, boolean pot) {
        if (pot) {
            return Side.SET_ASIDE;
        }
        if (role == null) {
            return Side.OUTSIDE;
        }
        return role == AccountRole.EVERYDAY ? Side.AVAILABLE : Side.SET_ASIDE;
    }

    /** R49: the tick "Zählt als Sparen" is preselected when exactly one side is set aside and the other available. */
    public static boolean preselected(Side from, Side to) {
        return (from == Side.AVAILABLE && to == Side.SET_ASIDE) || (from == Side.SET_ASIDE && to == Side.AVAILABLE);
    }

    /**
     * R49, E24: the saving amount of a ticked older transfer without a chosen direction (E31): +amount when the money goes to a set-aside side (Sparen),
     * else −amount (Entsparen). The amount is taken without its sign.
     */
    public static BigDecimal amount(BigDecimal amount, Side to) {
        return to == Side.SET_ASIDE ? amount.abs() : amount.abs().negate();
    }

    /**
     * E31: the preselected direction of a ticked transfer: Entsparen when the money goes to available money and does not
     * come from it, otherwise Sparen.
     */
    public static boolean withdrawal(Side from, Side to) {
        return to == Side.AVAILABLE && from != Side.AVAILABLE;
    }

    /**
     * E40: the preselected direction of an imported row whose other side is unknown (E23): an inflow comes from set-aside
     * money, an outflow goes where the own account is not.
     */
    public static boolean withdrawalOfRow(boolean inflow, Side own) {
        // The unknown side is the opposite of the own one, like the target of a single outflow (E23)
        return inflow ? withdrawal(unknownTarget(own), own) : withdrawal(own, unknownTarget(own));
    }

    /**
     * E23: the to side of a single outflow whose other side is not in the app (older bookings, automatic entries):
     * money leaving available money goes somewhere set aside, money leaving set-aside money becomes available.
     */
    public static Side unknownTarget(Side from) {
        return from == Side.AVAILABLE ? Side.SET_ASIDE : Side.AVAILABLE;
    }

    /**
     * R58 (section 28): the saving amount of a trade with cash as its money side. A buy is a transfer from the account
     * into the asset, which is set aside: from available money it is Sparen (+cash). A sale onto available money is
     * Entsparen (−cash). From or to set-aside money (the depot cash) and outside the app it is neutral.
     */
    public static BigDecimal tradeSaving(boolean buy, Side money, BigDecimal cash) {
        if (money != Side.AVAILABLE) {
            return BigDecimal.ZERO;
        }
        return buy ? cash.abs() : cash.abs().negate();
    }

    /** R59: income counts as income only on available money; on a savings or depot account it stays set aside. */
    public static boolean incomeCounts(Side account) {
        return account == Side.AVAILABLE;
    }
}
