package io.github.mirco104.budget.wealth;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * R65, R69 (Sparpläne, flow "Sparrate → Sparpläne, Spartöpfe, noch frei"): the Sparrate of the month is the monthly
 * share of every saving item (P2) plus the monthly rate of every reserve (R51, R52). A saving item that is a savings
 * plan flows into the savings plans, one with a saving goal (and no savings plan) into the Spartöpfe, the rest is
 * still free. All amounts per month, scale 2.
 */
public final class SavingRateFlow {

    /** A saving item of the month: its monthly share, whether it is a savings plan, its saving goal (or null). */
    public record Item(UUID itemKey, BigDecimal monthly, boolean plan, Long goalId) {
    }

    public record Flow(BigDecimal rate, BigDecimal plans, BigDecimal pots, BigDecimal free) {
    }

    private SavingRateFlow() {
    }

    public static Flow of(List<Item> items, List<BigDecimal> reserveRates) {
        BigDecimal plans = BigDecimal.ZERO;
        BigDecimal goals = BigDecimal.ZERO;
        BigDecimal free = BigDecimal.ZERO;
        for (Item item : items) {
            if (item.plan()) {
                plans = plans.add(item.monthly());
            } else if (item.goalId() != null) {
                goals = goals.add(item.monthly());
            } else {
                free = free.add(item.monthly());
            }
        }
        BigDecimal pots = reserveRates.stream().reduce(goals, BigDecimal::add);
        return new Flow(money(plans.add(pots).add(free)), money(plans), money(pots), money(free));
    }

    /** The monthly share per saving goal from its items that are no savings plan. */
    public static Map<Long, BigDecimal> goalMonthly(List<Item> items) {
        Map<Long, BigDecimal> result = new LinkedHashMap<>();
        items.stream().filter(i -> !i.plan() && i.goalId() != null)
                .forEach(i -> result.merge(i.goalId(), i.monthly(), BigDecimal::add));
        result.replaceAll((k, v) -> money(v));
        return result;
    }

    /** The split of a rate as monthly amounts: amount × monthly ÷ rate each, rounded down to the cent. */
    public static List<BigDecimal> monthlyParts(BigDecimal rate, BigDecimal monthly, List<BigDecimal> amounts) {
        List<BigDecimal> parts = new ArrayList<>();
        for (BigDecimal amount : amounts) {
            parts.add(rate.signum() == 0 ? money(BigDecimal.ZERO)
                    : amount.multiply(monthly).divide(rate, 2, RoundingMode.DOWN));
        }
        return parts;
    }

    /** What of the monthly share has no part (at least 0). */
    public static BigDecimal open(BigDecimal monthly, List<BigDecimal> parts) {
        BigDecimal rest = parts.stream().reduce(monthly, BigDecimal::subtract);
        return money(rest.max(BigDecimal.ZERO));
    }

    private static BigDecimal money(BigDecimal value) {
        return value.setScale(2, RoundingMode.HALF_UP);
    }
}
