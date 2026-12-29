package io.github.mirco104.budget.wealth;

import io.github.mirco104.budget.plan.RhythmUnit;
import io.github.mirco104.budget.plan.TermSchedule;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * R80: from when a change of a savings plan counts. Past terms never change and no month gets a second term, so a change
 * of amount, rhythm, day, account or depot waits for the month after the last one with a term up to today or one that is
 * answered already, also ahead of time.
 */
public final class SavingsPlanChange {

    /** The longest rhythm (52 months) shows every difference between two schedules in this time. */
    private static final int COMPARED_MONTHS = 53;

    /** What makes a change wait; the rhythm fields are null without a fixed day. */
    public record State(BigDecimal amount, RhythmUnit unit, Integer count, LocalDate anchor, long accountId,
            Long depotId) {

        /** Whether both save the same from the month on; another first term with the same terms after it is no change. */
        public boolean same(State other, YearMonth from) {
            return amount.abs().compareTo(other.amount.abs()) == 0 && accountId == other.accountId
                    && Objects.equals(depotId, other.depotId) && sameTerms(other, from);
        }

        public boolean sameTerms(State other, YearMonth from) {
            return terms(from).equals(other.terms(from));
        }

        private List<LocalDate> terms(YearMonth from) {
            return unit == null || count == null || anchor == null ? List.of()
                    : new TermSchedule(unit, count, anchor, from, null)
                            .termsBetween(from.atDay(1), from.plusMonths(COMPARED_MONTHS).atEndOfMonth());
        }
    }

    private SavingsPlanChange() {
    }

    /** The month from which such a change counts, by the terms so far; answered are those paid, bought or skipped. */
    public static YearMonth month(List<LocalDate> terms, Set<LocalDate> answered, LocalDate today) {
        YearMonth month = YearMonth.from(today);
        return terms.stream()
                .filter(t -> !t.isBefore(month.atDay(1)) && (!t.isAfter(today) || answered.contains(t)))
                .map(t -> YearMonth.from(t).plusMonths(1))
                .max(YearMonth::compareTo).orElse(month);
    }
}
