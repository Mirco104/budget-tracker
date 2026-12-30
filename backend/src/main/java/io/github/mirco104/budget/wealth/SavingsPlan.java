package io.github.mirco104.budget.wealth;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * R65: a savings plan is a saving item with a split per asset from a month ("gilt ab"). A sum below the rate leaves a
 * rest open (it stays on the depot account), a sum above it is an error. Every term from the first split on is a run,
 * open until the user confirms it (F5) or marks it skipped.
 */
public final class SavingsPlan {

    public record Share(long assetId, BigDecimal amount) {
    }

    /** validTo is the last month of the split, null while it goes on (R80, "Nicht mehr investieren" ends it). */
    public record Version(YearMonth validFrom, YearMonth validTo, List<Share> shares) {
    }

    public enum RunState {
        OPEN, DONE, SKIPPED
    }

    /** R79: a stored answer to the term date; null for one saved before AP 40, it counts for all terms of the month. */
    public record Answer(YearMonth month, LocalDate date, RunState state) {
    }

    public record Run(LocalDate date, RunState state, List<Share> shares) {
    }

    private SavingsPlan() {
    }

    /** The split of the month: the version with the latest "gilt ab" up to it; empty before the first and after its end. */
    public static List<Share> splitAt(List<Version> versions, YearMonth month) {
        return versions.stream()
                .filter(v -> !v.validFrom().isAfter(month))
                .max(Comparator.comparing(Version::validFrom))
                .filter(v -> v.validTo() == null || !v.validTo().isBefore(month))
                .map(Version::shares)
                .orElse(List.of());
    }

    /** The rest of the rate without a share; throws when the shares add up to more than the rate. */
    public static BigDecimal open(BigDecimal rate, List<Share> shares) {
        BigDecimal sum = sum(shares.stream().map(Share::amount).toList());
        if (sum.compareTo(rate.abs()) > 0) {
            throw new IllegalArgumentException("split above rate");
        }
        return rate.abs().subtract(sum).setScale(2, RoundingMode.HALF_UP);
    }

    /** R81: the shares of a rate; when it is lower than their sum, they are cut in proportion and add up to it. */
    public static List<Share> fit(BigDecimal rate, List<Share> shares) {
        List<BigDecimal> amounts = shares.stream().map(Share::amount).toList();
        if (sum(amounts).compareTo(rate.abs()) <= 0) {
            return shares;
        }
        List<BigDecimal> cut = scale(amounts, rate.abs());
        List<Share> result = new ArrayList<>();
        for (int i = 0; i < shares.size(); i++) {
            result.add(new Share(shares.get(i).assetId(), cut.get(i)));
        }
        return result;
    }

    /** R81: the amounts in proportion so that they add up to the total; the rounding goes to the largest one. */
    static List<BigDecimal> scale(List<BigDecimal> amounts, BigDecimal total) {
        BigDecimal sum = sum(amounts);
        if (sum.signum() == 0) {
            return amounts;
        }
        List<BigDecimal> scaled = new ArrayList<>();
        int largest = 0;
        for (int i = 0; i < amounts.size(); i++) {
            scaled.add(amounts.get(i).multiply(total).divide(sum, 2, RoundingMode.DOWN));
            if (amounts.get(i).compareTo(amounts.get(largest)) > 0) {
                largest = i;
            }
        }
        scaled.set(largest, scaled.get(largest).add(total.setScale(2, RoundingMode.HALF_UP).subtract(sum(scaled))));
        return scaled;
    }

    private static BigDecimal sum(List<BigDecimal> amounts) {
        return amounts.stream().reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    /** R79: the answer to a term, its own before the one of its month; null when there is none. */
    public static RunState answer(List<Answer> answers, LocalDate term) {
        return answers.stream()
                .filter(a -> a.date() == null ? a.month().equals(YearMonth.from(term)) : a.date().equals(term))
                .min(Comparator.comparing(a -> a.date() == null))
                .map(Answer::state)
                .orElse(null);
    }

    /**
     * R79: one run per term that has a split, newest first. A term skipped under "Erwartet" (P7) without an answer of
     * its own is skipped.
     */
    public static List<Run> runs(List<LocalDate> terms, List<Version> versions, List<Answer> answers,
            Set<LocalDate> skipped) {
        return terms(terms, versions, answers, skipped).stream().filter(run -> !run.shares().isEmpty()).toList();
    }

    /** As runs, but also the terms without a split: where nothing is confirmed, only the transfer counts (R83). */
    public static List<Run> terms(List<LocalDate> terms, List<Version> versions, List<Answer> answers,
            Set<LocalDate> skipped) {
        return terms.stream().sorted(Comparator.reverseOrder()).map(term -> {
            RunState answer = answer(answers, term);
            return new Run(term, answer != null ? answer : skipped.contains(term) ? RunState.SKIPPED : RunState.OPEN,
                    splitAt(versions, YearMonth.from(term)));
        }).toList();
    }

    /**
     * R79: the purchase of a term is already in the holdings when every asset of its split has one on or after that day.
     * lastHolding is the day of the latest holding per asset in the depot of the term.
     */
    public static boolean held(List<Share> shares, Map<Long, LocalDate> lastHolding, LocalDate term) {
        return !shares.isEmpty() && shares.stream().map(s -> lastHolding.get(s.assetId()))
                .allMatch(day -> day != null && !day.isBefore(term));
    }

    /** R65: "ca. … Stück" at the day price, a hint only; never stored. */
    public static BigDecimal aboutUnits(BigDecimal amount, BigDecimal price) {
        if (price == null || price.signum() <= 0) {
            return null;
        }
        return amount.divide(price, 3, RoundingMode.HALF_UP);
    }

    /**
     * R69: the buys of a run pay from the depot cash. need and cash per depot; the shortfall is the sum of what each
     * depot lacks (null when the cash is enough), so that confirming can warn.
     */
    public static BigDecimal shortfall(Map<Long, BigDecimal> need, Map<Long, BigDecimal> cash) {
        BigDecimal missing = BigDecimal.ZERO;
        for (Map.Entry<Long, BigDecimal> entry : need.entrySet()) {
            BigDecimal left = cash.getOrDefault(entry.getKey(), BigDecimal.ZERO).subtract(entry.getValue());
            if (left.signum() < 0) {
                missing = missing.subtract(left);
            }
        }
        return missing.signum() == 0 ? null : missing.setScale(2, RoundingMode.HALF_UP);
    }
}
