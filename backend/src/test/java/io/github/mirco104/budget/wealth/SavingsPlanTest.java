package io.github.mirco104.budget.wealth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.mirco104.budget.wealth.SavingsPlan.Answer;
import io.github.mirco104.budget.wealth.SavingsPlan.Run;
import io.github.mirco104.budget.wealth.SavingsPlan.RunState;
import io.github.mirco104.budget.wealth.SavingsPlan.Share;
import io.github.mirco104.budget.wealth.SavingsPlan.Version;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** R65: the split of a savings plan from a month, the open rest and the runs to confirm. */
class SavingsPlanTest {

    private static final List<Version> VERSIONS = List.of(
            new Version(YearMonth.parse("2026-01"), null, List.of(new Share(1, new BigDecimal("150")), new Share(2, new BigDecimal("50")))),
            new Version(YearMonth.parse("2026-07"), null, List.of(new Share(1, new BigDecimal("200")))));

    @Test
    void theSplitOfAMonthIsTheLatestFromBeforeIt() {
        assertThat(SavingsPlan.splitAt(VERSIONS, YearMonth.parse("2026-06"))).hasSize(2);
        assertThat(SavingsPlan.splitAt(VERSIONS, YearMonth.parse("2026-07"))).extracting(Share::assetId).containsExactly(1L);
        assertThat(SavingsPlan.splitAt(VERSIONS, YearMonth.parse("2025-12"))).isEmpty();
    }

    @Test
    void lessThanTheRateLeavesARestOpenAndMoreIsAnError() {
        assertThat(SavingsPlan.open(new BigDecimal("250"), VERSIONS.get(0).shares())).isEqualByComparingTo("50.00");
        assertThat(SavingsPlan.open(new BigDecimal("200"), VERSIONS.get(0).shares())).isEqualByComparingTo("0.00");
        assertThatThrownBy(() -> SavingsPlan.open(new BigDecimal("199.99"), VERSIONS.get(0).shares()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void aSplitThatEndedCountsNoLongerUntilANewOneStarts() {
        List<Version> ended = List.of(
                new Version(YearMonth.parse("2026-01"), YearMonth.parse("2026-03"), VERSIONS.get(0).shares()),
                new Version(YearMonth.parse("2026-06"), null, VERSIONS.get(1).shares()));

        assertThat(SavingsPlan.splitAt(ended, YearMonth.parse("2026-03"))).hasSize(2);
        assertThat(SavingsPlan.splitAt(ended, YearMonth.parse("2026-04"))).isEmpty();
        assertThat(SavingsPlan.splitAt(ended, YearMonth.parse("2026-06"))).hasSize(1);
    }

    private static LocalDate day(String date) {
        return LocalDate.parse(date);
    }

    /** The answer of one term (R79). */
    private static Answer of(String date, RunState state) {
        return new Answer(YearMonth.from(day(date)), day(date), state);
    }

    /** An answer saved before AP 40, for the whole month. */
    private static Answer month(String month, RunState state) {
        return new Answer(YearMonth.parse(month), null, state);
    }

    @Test
    void everyTermWithASplitIsARunOpenUntilConfirmedOrSkipped() {
        List<Run> runs = SavingsPlan.runs(
                List.of(day("2025-12-01"), day("2026-01-01"), day("2026-02-02"), day("2026-03-02")),
                VERSIONS, List.of(of("2026-01-01", RunState.DONE), of("2026-02-02", RunState.SKIPPED)), Set.of());

        // Newest first; a term before the first split is no run
        assertThat(runs).extracting(Run::date).containsExactly(day("2026-03-02"), day("2026-02-02"), day("2026-01-01"));
        assertThat(runs).extracting(Run::state).containsExactly(RunState.OPEN, RunState.SKIPPED, RunState.DONE);
        assertThat(runs.get(0).shares()).hasSize(2);
    }

    @Test
    void eachTermOfAWeeklyPlanIsAnsweredOnItsOwn() {
        List<LocalDate> weeks = List.of(day("2026-02-04"), day("2026-02-11"), day("2026-02-18"), day("2026-02-25"));

        List<Run> runs = SavingsPlan.runs(weeks, VERSIONS,
                List.of(of("2026-02-04", RunState.DONE), of("2026-02-18", RunState.SKIPPED)), Set.of(day("2026-02-25")));

        assertThat(runs).extracting(Run::date).containsExactly(weeks.get(3), weeks.get(2), weeks.get(1), weeks.get(0));
        // The last one was skipped under "Erwartet" (P7)
        assertThat(runs).extracting(Run::state)
                .containsExactly(RunState.SKIPPED, RunState.SKIPPED, RunState.OPEN, RunState.DONE);
    }

    @Test
    void anAnswerFromBeforeCountsForAllTermsOfItsMonth() {
        List<Run> runs = SavingsPlan.runs(List.of(day("2026-02-18"), day("2026-02-25"), day("2026-03-04")), VERSIONS,
                List.of(month("2026-02", RunState.DONE)), Set.of());

        assertThat(runs).extracting(Run::state).containsExactly(RunState.OPEN, RunState.DONE, RunState.DONE);
    }

    @Test
    void theAnswerOfTheTermGoesBeforeTheOneOfItsMonth() {
        List<Answer> answers = List.of(month("2026-02", RunState.SKIPPED), of("2026-02-18", RunState.DONE));

        assertThat(SavingsPlan.answer(answers, day("2026-02-18"))).isEqualTo(RunState.DONE);
        assertThat(SavingsPlan.answer(answers, day("2026-02-25"))).isEqualTo(RunState.SKIPPED);
        assertThat(SavingsPlan.answer(answers, day("2026-03-04"))).isNull();
    }

    @Test
    void aboutUnitsAtTheDayPrice() {
        assertThat(SavingsPlan.aboutUnits(new BigDecimal("150"), new BigDecimal("98.20"))).isEqualByComparingTo("1.527");
        assertThat(SavingsPlan.aboutUnits(new BigDecimal("150"), null)).isNull();
    }

    @Test
    void theShortfallIsWhatTheDepotCashLacksPerDepot() {
        // Depot 10 needs 250 and has 100, depot 20 needs 50 and has 80: 150 are missing
        Map<Long, BigDecimal> need = Map.of(10L, new BigDecimal("250"), 20L, new BigDecimal("50"));
        Map<Long, BigDecimal> cash = Map.of(10L, new BigDecimal("100"), 20L, new BigDecimal("80"));
        assertThat(SavingsPlan.shortfall(need, cash)).isEqualByComparingTo("150.00");
        // Enough cash, or a depot without any cash entry
        assertThat(SavingsPlan.shortfall(Map.of(10L, new BigDecimal("100")), cash)).isNull();
        assertThat(SavingsPlan.shortfall(Map.of(30L, new BigDecimal("40")), cash)).isEqualByComparingTo("40.00");
        // Cash that is already negative counts in full
        assertThat(SavingsPlan.shortfall(Map.of(10L, new BigDecimal("10")), Map.of(10L, new BigDecimal("-5"))))
                .isEqualByComparingTo("15.00");
    }

    @Test
    void aTermIsHeldWhenEveryAssetHasAHoldingOnOrAfterIt() {
        List<Share> split = List.of(new Share(1, BigDecimal.TEN), new Share(2, BigDecimal.TEN));
        LocalDate term = LocalDate.of(2026, 12, 1);

        assertThat(SavingsPlan.held(split, Map.of(1L, term, 2L, term.plusDays(9)), term)).isTrue();
        assertThat(SavingsPlan.held(split, Map.of(1L, term, 2L, term.minusDays(1)), term)).isFalse();
        assertThat(SavingsPlan.held(split, Map.of(1L, term), term)).isFalse();
        assertThat(SavingsPlan.held(List.of(), Map.of(1L, term), term)).isFalse();
    }

    @Test
    void aRateBelowTheSplitCutsTheSharesInProportion() {
        List<Share> split = List.of(new Share(1, new BigDecimal("40")), new Share(2, new BigDecimal("20")));

        assertThat(SavingsPlan.fit(new BigDecimal("-30"), split))
                .containsExactly(new Share(1, new BigDecimal("20.00")), new Share(2, new BigDecimal("10.00")));
        // The rounding goes to the largest part
        assertThat(SavingsPlan.fit(new BigDecimal("50"), split))
                .containsExactly(new Share(1, new BigDecimal("33.34")), new Share(2, new BigDecimal("16.66")));
        assertThat(SavingsPlan.fit(new BigDecimal("60"), split)).isEqualTo(split);
        assertThat(SavingsPlan.fit(new BigDecimal("100"), split)).isEqualTo(split);
    }
}
