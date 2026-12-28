package io.github.mirco104.budget.plan;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Collection;
import java.util.List;

/**
 * From which month a change of a planned item applies, rule P14 from docs/spezifikation.md, section 19. No Spring
 * dependencies.
 */
public final class TermChange {

    private TermChange() {
    }

    /**
     * The month "Gilt ab" itself, or the month after the last month from it on that has a done term (fulfilled or
     * skipped) and would get other terms with the changed rhythm or day. The dates decide, not the anchor: the same
     * day counted from another month is no change.
     *
     * @param before the terms so far; null without a fixed date
     * @param after the terms after the change; null without a fixed date
     * @param doneTerms planned dates of the done terms so far
     */
    public static YearMonth effectiveFrom(
            TermSchedule before, TermSchedule after, YearMonth validFrom, Collection<LocalDate> doneTerms) {
        return doneTerms.stream()
                .map(YearMonth::from)
                .filter(month -> !month.isBefore(validFrom))
                .filter(month -> !termsIn(before, month).equals(termsIn(after, month)))
                .map(month -> month.plusMonths(1))
                .max(YearMonth::compareTo)
                .orElse(validFrom);
    }

    private static List<LocalDate> termsIn(TermSchedule schedule, YearMonth month) {
        return schedule == null ? List.of() : schedule.termsBetween(month.atDay(1), month.atEndOfMonth());
    }
}
