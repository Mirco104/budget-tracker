package io.github.mirco104.budget.plan;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.mirco104.budget.plan.Fulfillment.Status;
import io.github.mirco104.budget.wealth.SavingsPlan.RunState;
import java.time.LocalDate;
import java.time.YearMonth;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** Decision 132: status and open money of a savings plan term for every combination of transfer and run. */
class SavingsPlanTermTest {

    private static final YearMonth SPLIT = YearMonth.of(2026, 11);

    /** byTransfer is the status by P5: FULFILLED means the transfer is booked. */
    @ParameterizedTest
    @CsvSource({
            "EXPECTED,  OPEN,    EXPECTED,  true",
            "MISSED,    OPEN,    MISSED,    true",
            "FULFILLED, OPEN,    IN_DEPOT,  false",
            "SKIPPED,   OPEN,    SKIPPED,   false",
            "EXPECTED,  DONE,    FULFILLED, true",
            "MISSED,    DONE,    FULFILLED, true",
            "FULFILLED, DONE,    FULFILLED, false",
            // The user said the transfer falls away, but bought: done, and no money leaves any more
            "SKIPPED,   DONE,    FULFILLED, false",
            "EXPECTED,  SKIPPED, SKIPPED,   false",
            "MISSED,    SKIPPED, SKIPPED,   false",
            "FULFILLED, SKIPPED, SKIPPED,   false",
            "SKIPPED,   SKIPPED, SKIPPED,   false"})
    void withASplitTheRunDecidesTheStatusAndTheTransferTheMoney(
            Status byTransfer, RunState run, Status status, boolean open) {
        SavingsPlanTerm term = SavingsPlanTerm.of(byTransfer, LocalDate.parse("2026-12-01"), SPLIT, run);

        assertThat(term.status()).isEqualTo(status);
        assertThat(term.open()).isEqualTo(open);
        assertThat(term.run()).isEqualTo(run);
    }

    @ParameterizedTest
    @CsvSource({"EXPECTED, true", "MISSED, true", "FULFILLED, false", "SKIPPED, false"})
    void withoutASplitTheTransferDecides(Status byTransfer, boolean open) {
        SavingsPlanTerm term = SavingsPlanTerm.of(byTransfer, LocalDate.parse("2026-12-01"), null, null);

        assertThat(term).isEqualTo(new SavingsPlanTerm(byTransfer, open, null));
    }

    @Test
    void theSplitCountsFromTheFirstDayOfItsMonth() {
        assertThat(SavingsPlanTerm.of(Status.FULFILLED, LocalDate.parse("2026-10-31"), SPLIT, RunState.SKIPPED))
                .isEqualTo(new SavingsPlanTerm(Status.FULFILLED, false, null));
        assertThat(SavingsPlanTerm.of(Status.FULFILLED, LocalDate.parse("2026-11-01"), SPLIT, null))
                .isEqualTo(new SavingsPlanTerm(Status.IN_DEPOT, false, RunState.OPEN));
        assertThat(SavingsPlanTerm.of(Status.FULFILLED, LocalDate.parse("2026-11-30"), SPLIT, null).status())
                .isEqualTo(Status.IN_DEPOT);
    }
}
