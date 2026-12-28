package io.github.mirco104.budget.plan;

import io.github.mirco104.budget.plan.Fulfillment.Status;
import io.github.mirco104.budget.wealth.SavingsPlan.RunState;
import java.time.LocalDate;
import java.time.YearMonth;

/**
 * Decision 132 (P5, R65, R69): the status of a term of a saving item with a split. Its run decides: confirmed is
 * fulfilled, and money that is transferred but not bought with is TRANSFERRED, also when the month was skipped afterwards.
 * A term skipped under "Erwartet" (or whose booking was deleted) skips the run too. open says whether the money still has
 * to leave the account (P12): until the transfer is booked, except skipped; after a purchase it has to in any case.
 * run is null for a term without a split; its status stays that of P5. No Spring dependencies.
 */
public record SavingsPlanTerm(Status status, boolean open, RunState run) {

    /**
     * R79 below the precision TRADES: nothing is confirmed there, so the transfer fulfils the term of an open run, as
     * without a split. Confirmed and skipped runs stay as they are.
     */
    public SavingsPlanTerm withoutConfirming() {
        return run != RunState.OPEN ? this
                : new SavingsPlanTerm(status == Status.TRANSFERRED ? Status.FULFILLED : status, open, null);
    }

    /**
     * byTransfer is the status by P5, FULFILLED exactly when the money is booked; firstSplit is the month of the first
     * split of the item (null without one); recorded is the run of the month of the term (null when not answered).
     */
    public static SavingsPlanTerm of(Status byTransfer, LocalDate date, YearMonth firstSplit, RunState recorded) {
        boolean unbooked = byTransfer == Status.EXPECTED || byTransfer == Status.MISSED;
        if (firstSplit == null || firstSplit.isAfter(YearMonth.from(date))) {
            return new SavingsPlanTerm(byTransfer, unbooked, null);
        }
        RunState run = recorded != null ? recorded : byTransfer == Status.SKIPPED ? RunState.SKIPPED : RunState.OPEN;
        Status status = switch (run) {
            case DONE -> Status.FULFILLED;
            case SKIPPED -> byTransfer == Status.FULFILLED ? Status.TRANSFERRED : Status.SKIPPED;
            case OPEN -> byTransfer == Status.FULFILLED ? Status.TRANSFERRED : byTransfer;
        };
        return new SavingsPlanTerm(status, run == RunState.DONE ? byTransfer != Status.FULFILLED : unbooked && run != RunState.SKIPPED, run);
    }
}
