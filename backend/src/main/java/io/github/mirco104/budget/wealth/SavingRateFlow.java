package io.github.mirco104.budget.wealth;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * R80, R81: what is saved in a month is the monthly share of every saving item (P2) plus the monthly rate of every
 * reserve (R51, R52). A saving item that is a savings plan is invested, everything else is set aside ("Zur Seite
 * legen"); of that the reserves and the items with a saving goal are the Spartöpfe. All amounts per month, scale 2.
 */
public final class SavingRateFlow {

    /** A saving item of the month: its monthly share, whether it is a savings plan, its saving goal (or null). */
    public record Item(UUID itemKey, BigDecimal monthly, boolean plan, Long goalId) {
    }

    /** rate = plans + aside; pots is the part of aside in the Spartöpfe. */
    public record Flow(BigDecimal rate, BigDecimal plans, BigDecimal aside, BigDecimal pots) {
    }

    private SavingRateFlow() {
    }

    public static Flow of(List<Item> items, List<BigDecimal> reserveRates) {
        BigDecimal plans = BigDecimal.ZERO;
        BigDecimal goals = BigDecimal.ZERO;
        BigDecimal rates = BigDecimal.ZERO;
        for (Item item : items) {
            if (item.plan()) {
                plans = plans.add(item.monthly());
            } else if (item.goalId() != null) {
                goals = goals.add(item.monthly());
            } else {
                rates = rates.add(item.monthly());
            }
        }
        BigDecimal pots = reserveRates.stream().reduce(goals, BigDecimal::add);
        BigDecimal aside = pots.add(rates);
        return new Flow(money(plans.add(aside)), money(plans), money(aside), money(pots));
    }

    /** The monthly share per saving goal from its items that are no savings plan. */
    public static Map<Long, BigDecimal> goalMonthly(List<Item> items) {
        Map<Long, BigDecimal> result = new LinkedHashMap<>();
        items.stream().filter(i -> !i.plan() && i.goalId() != null)
                .forEach(i -> result.merge(i.goalId(), i.monthly(), BigDecimal::add));
        result.replaceAll((k, v) -> money(v));
        return result;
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
