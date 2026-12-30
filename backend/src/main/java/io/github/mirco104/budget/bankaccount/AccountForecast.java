package io.github.mirco104.budget.bankaccount;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * R100 to R103 (section 31): the expected balance of an account at the end of the month, how it is divided into
 * reserves, saving goals and what is free, and the first shortage before that. No Spring dependencies.
 */
public final class AccountForecast {

    /** Money that still comes in (positive) or goes out (negative) on the day. */
    public record Flow(LocalDate date, BigDecimal amount) {
    }

    /** What a saving goal has at the end of the month (goalAtMonthEnd); a higher id was created later. */
    public record Goal(long id, BigDecimal stand) {
    }

    /** The monthly budget of a category on an account. */
    public record Budget(long accountId, long categoryId, BigDecimal planned) {
    }

    /**
     * incoming, outgoing and openBudgets without sign; goals the amount shown per saving goal (R102); free what is left
     * of monthEnd, negative when money is missing; rest the same with the full stand of every goal.
     */
    public record Result(BigDecimal incoming, BigDecimal outgoing, BigDecimal openBudgets, BigDecimal monthEnd,
            BigDecimal reserves, Map<Long, BigDecimal> goals, BigDecimal free, BigDecimal rest) {
    }

    /** R103: from the day on the account is below its lower limit, lowest is the lowest balance until it is back. */
    public record Shortage(LocalDate from, BigDecimal lowest) {
    }

    private AccountForecast() {
    }

    /** R100 to R102: balance is the one of today (P11). */
    public static Result of(BigDecimal balance, List<Flow> flows, BigDecimal openBudgets, BigDecimal reserves,
            List<Goal> goals) {
        BigDecimal incoming = sum(flows.stream().map(Flow::amount).filter(a -> a.signum() > 0).toList());
        BigDecimal outgoing = sum(flows.stream().map(Flow::amount).filter(a -> a.signum() < 0).toList()).negate();
        BigDecimal monthEnd = money(balance.add(incoming).subtract(outgoing).subtract(openBudgets));
        BigDecimal available = monthEnd.subtract(reserves);
        // R102: the oldest goal takes its part first, so what is missing leaves the last one
        BigDecimal left = available.max(BigDecimal.ZERO);
        Map<Long, BigDecimal> shown = new LinkedHashMap<>();
        for (Goal goal : goals.stream().sorted(Comparator.comparingLong(Goal::id)).toList()) {
            BigDecimal part = money(goal.stand().min(left));
            shown.put(goal.id(), part);
            left = left.subtract(part);
        }
        return new Result(incoming, outgoing, money(openBudgets), monthEnd, money(reserves), shown,
                money(available.subtract(sum(shown.values().stream().toList()))),
                money(available.subtract(sum(goals.stream().map(Goal::stand).toList()))));
    }

    /** R101: the stand of a saving goal at the end of the month with the terms of its Sparraten that are still open. */
    public static BigDecimal goalAtMonthEnd(BigDecimal stand, List<BigDecimal> openRates) {
        return money(stand.add(sum(openRates)));
    }

    /** R101: the stand of a reserve without what it still pays this month, which is a planned outflow already. */
    public static BigDecimal reserveAtMonthEnd(BigDecimal stand, List<BigDecimal> openPayments) {
        return money(stand.subtract(sum(openPayments)).max(BigDecimal.ZERO));
    }

    /**
     * R100: what is left of every budget, at least 0; spent per category, without sign. A category with budgets on
     * several accounts is spent on the first one first.
     */
    public static Map<Budget, BigDecimal> openBudgets(List<Budget> budgets, Map<Long, BigDecimal> spent) {
        Map<Long, BigDecimal> left = new HashMap<>(spent);
        Map<Budget, BigDecimal> open = new LinkedHashMap<>();
        for (Budget budget : budgets) {
            BigDecimal used = left.getOrDefault(budget.categoryId(), BigDecimal.ZERO).max(BigDecimal.ZERO).min(budget.planned());
            left.merge(budget.categoryId(), used.negate(), BigDecimal::add);
            open.put(budget, money(budget.planned().subtract(used)));
        }
        return open;
    }

    /**
     * R103: the first time the account falls below the limit, null without one: the flows summed per day, what is overdue
     * counts today, budgets do not count.
     */
    public static Shortage shortage(BigDecimal balance, List<Flow> flows, BigDecimal limit, LocalDate today) {
        TreeMap<LocalDate, BigDecimal> days = new TreeMap<>(Map.of(today, BigDecimal.ZERO));
        flows.forEach(f -> days.merge(f.date().isBefore(today) ? today : f.date(), f.amount(), BigDecimal::add));
        Shortage shortage = null;
        BigDecimal stand = balance;
        for (Map.Entry<LocalDate, BigDecimal> day : days.entrySet()) {
            stand = stand.add(day.getValue());
            if (AccountBalance.below(stand, limit)) {
                shortage = shortage == null ? new Shortage(day.getKey(), money(stand))
                        : new Shortage(shortage.from(), shortage.lowest().min(money(stand)));
            } else if (shortage != null) {
                return shortage;
            }
        }
        return shortage;
    }

    private static BigDecimal sum(List<BigDecimal> amounts) {
        return money(amounts.stream().reduce(BigDecimal.ZERO, BigDecimal::add));
    }

    private static BigDecimal money(BigDecimal value) {
        return value.setScale(2, RoundingMode.HALF_UP);
    }
}
