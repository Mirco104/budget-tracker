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
            "FULFILLED, OPEN,    TRANSFERRED,  false",
            "SKIPPED,   OPEN,    SKIPPED,   false",
            "EXPECTED,  DONE,    FULFILLED, true",
            "MISSED,    DONE,    FULFILLED, true",
            "FULFILLED, DONE,    FULFILLED, false",
            // Bought, but the booking of the transfer was deleted: its money still has to leave the account
            "SKIPPED,   DONE,    FULFILLED, true",
            "EXPECTED,  SKIPPED, SKIPPED,   false",
            "MISSED,    SKIPPED, SKIPPED,   false",
            "FULFILLED, SKIPPED, TRANSFERRED, false",
            "SKIPPED,   SKIPPED, SKIPPED,   false"})
    void withASplitTheRunDecidesTheStatusAndTheTransferTheMoney(
            Status byTransfer, RunState run, Status status, boolean open) {
        SavingsPlanTerm term = SavingsPlanTerm.of(byTransfer, LocalDate.parse("2026-12-01"), SPLIT, run);

        assertThat(term.status()).isEqualTo(status);
        assertThat(term.open()).isEqualTo(open);
        assertThat(term.run()).isEqualTo(run);
    }

    @Test
    void aSkippedTermSkipsItsRun() {
        assertThat(SavingsPlanTerm.of(Status.SKIPPED, LocalDate.parse("2026-12-01"), SPLIT, null))
                .isEqualTo(new SavingsPlanTerm(Status.SKIPPED, false, RunState.SKIPPED));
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
                .isEqualTo(new SavingsPlanTerm(Status.TRANSFERRED, false, RunState.OPEN));
        assertThat(SavingsPlanTerm.of(Status.FULFILLED, LocalDate.parse("2026-11-30"), SPLIT, null).status())
                .isEqualTo(Status.TRANSFERRED);
    }

    @ParameterizedTest
    @CsvSource({
            "FULFILLED, OPEN,    FULFILLED,   false, ",
            "EXPECTED,  OPEN,    EXPECTED,    true, ",
            "MISSED,    OPEN,    MISSED,      true, ",
            "EXPECTED,  DONE,    FULFILLED,   true,  DONE",
            "FULFILLED, DONE,    FULFILLED,   false, DONE",
            "MISSED,    SKIPPED, SKIPPED,     false, SKIPPED",
            "FULFILLED, SKIPPED, TRANSFERRED, false, SKIPPED"})
    void withoutConfirmingOnlyTheOpenRunIsFulfilledByTheTransfer(
            Status byTransfer, RunState run, Status status, boolean open, RunState shown) {
        // R79 below TRADES: answered runs stay as they are
        assertThat(SavingsPlanTerm.of(byTransfer, LocalDate.parse("2026-12-01"), SPLIT, run).withoutConfirming())
                .isEqualTo(new SavingsPlanTerm(status, open, shown));
    }
}
