package io.github.mirco104.budget.wealth;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.mirco104.budget.plan.RhythmUnit;
import io.github.mirco104.budget.wealth.SavingsPlanChange.State;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** R80: from when a change of a savings plan counts. */
class SavingsPlanChangeTest {

    private static final YearMonth DECEMBER = YearMonth.of(2026, 12);
    private static final YearMonth JANUARY = YearMonth.of(2027, 1);
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 28);

    private static State monthly(String amount, String anchor, long account, Long depot) {
        return new State(new BigDecimal(amount), RhythmUnit.MONTH, 1, LocalDate.parse(anchor), account, depot);
    }

    @Test
    void aTermOfTheMonthUpToTodayMovesAChangeToTheNextMonth() {
        assertThat(SavingsPlanChange.month(List.of(LocalDate.of(2026, 12, 1)), Set.of(), TODAY)).isEqualTo(JANUARY);
        assertThat(SavingsPlanChange.month(List.of(LocalDate.of(2026, 12, 28)), Set.of(), TODAY)).isEqualTo(JANUARY);
        assertThat(SavingsPlanChange.month(List.of(LocalDate.of(2026, 12, 29)), Set.of(), TODAY)).isEqualTo(DECEMBER);
        assertThat(SavingsPlanChange.month(List.of(LocalDate.of(2026, 11, 28)), Set.of(), TODAY)).isEqualTo(DECEMBER);
        assertThat(SavingsPlanChange.month(List.of(), Set.of(), TODAY)).isEqualTo(DECEMBER);
    }

    @Test
    void aTermAheadThatIsAnsweredAlreadyCountsLikeAPastOne() {
        LocalDate ahead = LocalDate.of(2026, 12, 30);
        assertThat(SavingsPlanChange.month(List.of(ahead), Set.of(ahead), TODAY)).isEqualTo(JANUARY);
        assertThat(SavingsPlanChange.month(List.of(ahead), Set.of(LocalDate.of(2027, 1, 1)), TODAY)).isEqualTo(DECEMBER);
        // P14: also one of a later month, answered ahead of time
        assertThat(SavingsPlanChange.month(List.of(LocalDate.of(2027, 1, 1)), Set.of(LocalDate.of(2027, 1, 1)), TODAY))
                .isEqualTo(JANUARY.plusMonths(1));
    }

    @Test
    void amountRhythmDayAccountAndDepotAreAChange() {
        State before = monthly("250", "2026-10-01", 1, 2L);

        assertThat(before.same(monthly("250.00", "2026-10-01", 1, 2L), DECEMBER)).isTrue();
        assertThat(before.same(monthly("251", "2026-10-01", 1, 2L), DECEMBER)).isFalse();
        assertThat(before.same(monthly("250", "2027-01-28", 1, 2L), DECEMBER)).isFalse();
        assertThat(before.same(new State(new BigDecimal("250"), RhythmUnit.MONTH, 3, LocalDate.of(2026, 10, 1), 1, 2L),
                DECEMBER)).isFalse();
        assertThat(before.same(monthly("250", "2026-10-01", 3, 2L), DECEMBER)).isFalse();
        assertThat(before.same(monthly("250", "2026-10-01", 1, 3L), DECEMBER)).isFalse();
        assertThat(before.same(monthly("250", "2026-10-01", 1, null), DECEMBER)).isFalse();
        assertThat(before.same(new State(new BigDecimal("250"), RhythmUnit.WEEK, 1, LocalDate.of(2026, 10, 1), 1, 2L),
                DECEMBER)).isFalse();
        assertThat(before.same(new State(new BigDecimal("250"), null, null, null, 1, 2L), DECEMBER)).isFalse();
    }

    @Test
    void anotherFirstTermWithTheSameTermsIsNoChange() {
        assertThat(monthly("250", "2026-10-01", 1, 2L).same(monthly("250", "2026-12-01", 1, 2L), DECEMBER)).isTrue();
        // The 31st and the 28th fall on different days
        assertThat(monthly("250", "2026-10-31", 1, 2L).same(monthly("250", "2026-10-28", 1, 2L), DECEMBER)).isFalse();
        State week = new State(BigDecimal.TEN, RhythmUnit.WEEK, 1, LocalDate.of(2026, 10, 5), 1, 2L);
        assertThat(week.same(new State(BigDecimal.TEN, RhythmUnit.WEEK, 1, LocalDate.of(2026, 11, 30), 1, 2L), DECEMBER)).isTrue();
        assertThat(week.same(new State(BigDecimal.TEN, RhythmUnit.WEEK, 1, LocalDate.of(2026, 12, 2), 1, 2L), DECEMBER)).isFalse();
        State none = new State(BigDecimal.TEN, null, null, null, 1, 2L);
        assertThat(none.same(new State(BigDecimal.TEN, null, null, null, 1, 2L), DECEMBER)).isTrue();
    }
}
