package io.github.mirco104.budget.wealth;

import io.github.mirco104.budget.user.WealthLevel;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * R78: due from the first of the month while a depot has no state in it, not with TRADES. lastDate is the last state of
 * the depots that are still missing, or of all when none is; null without one. No Spring dependencies.
 */
public record DepotStates(boolean due, LocalDate lastDate) {

    /** stateDates has one entry per depot that is not archived, null without any state. */
    public static DepotStates of(WealthLevel level, List<LocalDate> stateDates, LocalDate today) {
        List<LocalDate> missing = stateDates.stream()
                .filter(d -> d == null || YearMonth.from(d).isBefore(YearMonth.from(today))).toList();
        boolean due = level != WealthLevel.TRADES && !missing.isEmpty();
        return new DepotStates(due, (due ? missing : stateDates).stream().filter(Objects::nonNull)
                .max(Comparator.naturalOrder()).orElse(null));
    }
}
