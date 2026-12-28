package io.github.mirco104.budget.plan;

import io.github.mirco104.budget.plan.Fulfillment.Status;
import io.github.mirco104.budget.wealth.SavingsPlan.RunState;

/**
 * Decision 132 (P5, R65, R69): the status of a term of a saving item with a split. Its run decides: confirmed is
 * fulfilled, and money that is transferred but not bought with is TRANSFERRED, also when the run was skipped afterwards.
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
     * byTransfer is the status by P5, FULFILLED exactly when the money is booked; split says whether the item has a
     * split in the month of the term; answer is the one to its run (R79, null when not answered).
     */
    public static SavingsPlanTerm of(Status byTransfer, boolean split, RunState answer) {
        boolean unbooked = byTransfer == Status.EXPECTED || byTransfer == Status.MISSED;
        if (!split) {
            return new SavingsPlanTerm(byTransfer, unbooked, null);
        }
        RunState run = answer != null ? answer : byTransfer == Status.SKIPPED ? RunState.SKIPPED : RunState.OPEN;
        Status status = switch (run) {
            case DONE -> Status.FULFILLED;
            case SKIPPED -> byTransfer == Status.FULFILLED ? Status.TRANSFERRED : Status.SKIPPED;
            case OPEN -> byTransfer == Status.FULFILLED ? Status.TRANSFERRED : byTransfer;
        };
        return new SavingsPlanTerm(status, run == RunState.DONE ? byTransfer != Status.FULFILLED : unbooked && run != RunState.SKIPPED, run);
    }
}
