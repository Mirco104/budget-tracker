package io.github.mirco104.budget.wealth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.mirco104.budget.wealth.SavingsPlan.Run;
import io.github.mirco104.budget.wealth.SavingsPlan.RunState;
import io.github.mirco104.budget.wealth.SavingsPlan.Share;
import io.github.mirco104.budget.wealth.SavingsPlan.Version;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** R65: the split of a savings plan from a month, the open rest and the runs to confirm. */
class SavingsPlanTest {

    private static final List<Version> VERSIONS = List.of(
            new Version(YearMonth.parse("2026-01"), List.of(new Share(1, new BigDecimal("150")), new Share(2, new BigDecimal("50")))),
            new Version(YearMonth.parse("2026-07"), List.of(new Share(1, new BigDecimal("200")))));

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
    void everyTermWithASplitIsARunOpenUntilConfirmedOrSkipped() {
        List<Run> runs = SavingsPlan.runs(
                List.of(LocalDate.parse("2025-12-01"), LocalDate.parse("2026-01-01"), LocalDate.parse("2026-02-02"),
                        LocalDate.parse("2026-03-02")),
                VERSIONS, Map.of(YearMonth.parse("2026-01"), RunState.DONE, YearMonth.parse("2026-02"), RunState.SKIPPED));

        // Newest first; a term before the first split is no run
        assertThat(runs).extracting(Run::month).containsExactly(YearMonth.parse("2026-03"), YearMonth.parse("2026-02"),
                YearMonth.parse("2026-01"));
        assertThat(runs).extracting(Run::state).containsExactly(RunState.OPEN, RunState.SKIPPED, RunState.DONE);
        assertThat(runs.get(0).shares()).hasSize(2);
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
}
