package io.github.mirco104.budget.wealth;

import java.time.LocalDate;

/** R62: the periods 1M, 6M, YTD, 1J, 3J and Max. */
public enum HistoryPeriod {
    M1, M6, YTD, Y1, Y3, MAX;

    /** The first day of the period, never before the first entry (R63, decision 150); Max starts there. Today without an entry. */
    public LocalDate from(LocalDate today, LocalDate firstEntry) {
        if (firstEntry == null || firstEntry.isAfter(today)) {
            return today;
        }
        LocalDate start = switch (this) {
            case M1 -> today.minusMonths(1);
            case M6 -> today.minusMonths(6);
            case YTD -> today.withDayOfYear(1).minusDays(1);
            case Y1 -> today.minusYears(1);
            case Y3 -> today.minusYears(3);
            case MAX -> firstEntry;
        };
        return start.isBefore(firstEntry) ? firstEntry : start;
    }
}
