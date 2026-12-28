package io.github.mirco104.budget.plan;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import org.junit.jupiter.api.Test;

/** P14: a month with a done term keeps its terms when the day or the rhythm changes. */
class TermChangeTest {

    private static final YearMonth DECEMBER = YearMonth.of(2026, 12);

    @Test
    void anotherDayAppliesFromTheMonthAfterTheDoneTerm() {
        assertThat(effective(monthly("2026-12-01"), monthly("2026-12-28"), DECEMBER, "2026-12-01"))
                .isEqualTo(YearMonth.of(2027, 1));
    }

    @Test
    void withoutADoneTermTheChangeAppliesAtOnce() {
        assertThat(effective(monthly("2026-12-01"), monthly("2026-12-28"), DECEMBER)).isEqualTo(DECEMBER);
    }

    @Test
    void doneTermsBeforeGiltAbDoNotCount() {
        assertThat(effective(monthly("2026-10-01"), monthly("2026-12-28"), DECEMBER, "2026-10-01", "2026-11-01"))
                .isEqualTo(DECEMBER);
    }

    @Test
    void theLastMonthWithADoneTermCounts() {
        assertThat(effective(monthly("2026-10-01"), monthly("2026-10-15"), YearMonth.of(2026, 10),
                "2026-10-01", "2026-11-01", "2027-01-01")).isEqualTo(YearMonth.of(2027, 2));
    }

    @Test
    void theSameDayCountedFromAnotherMonthIsNoChange() {
        assertThat(effective(monthly("2026-10-01"), monthly("2026-12-01"), DECEMBER, "2026-12-01")).isEqualTo(DECEMBER);
        // An earlier "Gilt ab" for the import of old months
        TermSchedule earlier = new TermSchedule(RhythmUnit.MONTH, 1, LocalDate.of(2026, 1, 1), YearMonth.of(2026, 1), null);
        assertThat(effective(monthly("2026-10-01"), earlier, YearMonth.of(2026, 1), "2026-10-01", "2026-11-01"))
                .isEqualTo(YearMonth.of(2026, 1));
    }

    @Test
    void anotherRhythmOrNoneCountsLikeAnotherDay() {
        TermSchedule weekly = new TermSchedule(RhythmUnit.WEEK, 1, LocalDate.of(2026, 12, 1), DECEMBER, null);
        assertThat(effective(monthly("2026-12-01"), weekly, DECEMBER, "2026-12-01")).isEqualTo(YearMonth.of(2027, 1));
        assertThat(effective(monthly("2026-12-01"), null, DECEMBER, "2026-12-01")).isEqualTo(YearMonth.of(2027, 1));
        assertThat(effective(null, monthly("2026-12-01"), DECEMBER)).isEqualTo(DECEMBER);
    }

    private static TermSchedule monthly(String anchor) {
        LocalDate date = LocalDate.parse(anchor);
        return new TermSchedule(RhythmUnit.MONTH, 1, date, YearMonth.from(date), null);
    }

    private static YearMonth effective(TermSchedule before, TermSchedule after, YearMonth from, String... done) {
        return TermChange.effectiveFrom(before, after, from, List.of(done).stream().map(LocalDate::parse).toList());
    }
}
