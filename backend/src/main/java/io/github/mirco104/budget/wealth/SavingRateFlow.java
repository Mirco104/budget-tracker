package io.github.mirco104.budget.wealth;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.UUID;

/**
 * R80, R81: what is saved in a month is the monthly share of every saving item (P2). One that is a savings plan is
 * invested, every other one goes to an account (R106); reserves are no saving. All amounts per month, scale 2.
 */
public final class SavingRateFlow {

    /** A saving item of the month: its monthly share and whether it is a savings plan. */
    public record Item(UUID itemKey, BigDecimal monthly, boolean plan) {
    }

    /** rate = plans + accounts. */
    public record Flow(BigDecimal rate, BigDecimal plans, BigDecimal accounts, BigDecimal reserves) {
    }

    private SavingRateFlow() {
    }

    public static Flow of(List<Item> items, List<BigDecimal> reserveRates) {
        BigDecimal plans = BigDecimal.ZERO;
        BigDecimal accounts = BigDecimal.ZERO;
        for (Item item : items) {
            if (item.plan()) {
                plans = plans.add(item.monthly());
            } else {
                accounts = accounts.add(item.monthly());
            }
        }
        BigDecimal reserves = reserveRates.stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        return new Flow(money(plans.add(accounts)), money(plans), money(accounts), money(reserves));
    }

    /**
     * R81: the split of a rate as monthly amounts. They add up to the monthly share as the amounts add up to the rate;
     * the rounding goes to the largest part, never into the open rest.
     */
    public static List<BigDecimal> monthlyParts(BigDecimal rate, BigDecimal monthly, List<BigDecimal> amounts) {
        BigDecimal sum = amounts.stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        if (rate.signum() == 0 || sum.compareTo(rate) >= 0) {
            return SavingsPlan.scale(amounts, money(monthly));
        }
        return SavingsPlan.scale(amounts, sum.multiply(monthly).divide(rate, 2, RoundingMode.HALF_UP));
    }

    /** What of the monthly share has no part (at least 0). */
    public static BigDecimal open(BigDecimal monthly, List<BigDecimal> parts) {
        BigDecimal rest = parts.stream().reduce(money(monthly), BigDecimal::subtract);
        return money(rest.max(BigDecimal.ZERO));
    }

    private static BigDecimal money(BigDecimal value) {
        return value.setScale(2, RoundingMode.HALF_UP);
    }
}
