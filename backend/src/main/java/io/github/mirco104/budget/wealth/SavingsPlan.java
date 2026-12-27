package io.github.mirco104.budget.wealth;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * R65: a savings plan is a saving item with a split per asset from a month ("gilt ab"). A sum below the rate leaves a
 * rest open (it stays on the depot account), a sum above it is an error. Every term from the first split on is a run,
 * open until the user confirms it (F5) or marks it skipped.
 */
public final class SavingsPlan {

    public record Share(long assetId, BigDecimal amount) {
    }

    public record Version(YearMonth validFrom, List<Share> shares) {
    }

    public enum RunState {
        OPEN, DONE, SKIPPED
    }

    public record Run(YearMonth month, LocalDate date, RunState state, List<Share> shares) {
    }

    private SavingsPlan() {
    }

    /** The split of the month: the version with the latest "gilt ab" up to it; empty before the first. */
    public static List<Share> splitAt(List<Version> versions, YearMonth month) {
        return versions.stream()
                .filter(v -> !v.validFrom().isAfter(month))
                .max(Comparator.comparing(Version::validFrom))
                .map(Version::shares)
                .orElse(List.of());
    }

    /** The rest of the rate without a share; throws when the shares add up to more than the rate. */
    public static BigDecimal open(BigDecimal rate, List<Share> shares) {
        BigDecimal sum = shares.stream().map(Share::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
        if (sum.compareTo(rate.abs()) > 0) {
            throw new IllegalArgumentException("split above rate");
        }
        return rate.abs().subtract(sum).setScale(2, RoundingMode.HALF_UP);
    }

    /** The runs of the terms that have a split, newest first. */
    public static List<Run> runs(List<LocalDate> terms, List<Version> versions, Map<YearMonth, RunState> recorded) {
        return runs(terms, versions, recorded, java.util.Set.of());
    }

    /** The same with the terms skipped under "Erwartet" (P7): without an answer for the month their run is skipped. */
    public static List<Run> runs(List<LocalDate> terms, List<Version> versions, Map<YearMonth, RunState> recorded,
            java.util.Set<LocalDate> skipped) {
        List<Run> runs = new ArrayList<>();
        for (LocalDate term : terms) {
            YearMonth month = YearMonth.from(term);
            List<Share> shares = splitAt(versions, month);
            if (shares.isEmpty()) {
                continue;
            }
            runs.add(new Run(month, term, recorded.getOrDefault(month, skipped.contains(term) ? RunState.SKIPPED : RunState.OPEN), shares));
        }
        runs.sort(Comparator.comparing(Run::month).reversed());
        return runs;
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
