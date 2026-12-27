package io.github.mirco104.budget.plan;

import io.github.mirco104.budget.plan.Fulfillment.Status;
import io.github.mirco104.budget.wealth.SavingsPlan.RunState;
import java.time.LocalDate;
import java.time.YearMonth;

/**
 * Decision 132 (P5, R65, R69): the status of a term of a saving item with a split. Its run decides: confirmed is
 * fulfilled, skipped is skipped, and money that is transferred but not bought with yet is "im Depot". open says whether
 * the money still has to leave the account (P12): until the transfer is booked, whatever the status, except skipped.
 * run is null for a term without a split; its status stays that of P5. No Spring dependencies.
 */
public record SavingsPlanTerm(Status status, boolean open, RunState run) {

    /**
     * byTransfer is the status by P5, FULFILLED exactly when the money is booked; firstSplit is the month of the first
     * split of the item (null without one); recorded is the run of the month of the term (null when not answered).
     */
    public static SavingsPlanTerm of(Status byTransfer, LocalDate date, YearMonth firstSplit, RunState recorded) {
        boolean unbooked = byTransfer == Status.EXPECTED || byTransfer == Status.MISSED;
        if (firstSplit == null || firstSplit.isAfter(YearMonth.from(date))) {
            return new SavingsPlanTerm(byTransfer, unbooked, null);
        }
        RunState run = recorded == null ? RunState.OPEN : recorded;
        Status status = switch (run) {
            case DONE -> Status.FULFILLED;
            case SKIPPED -> Status.SKIPPED;
            case OPEN -> byTransfer == Status.FULFILLED ? Status.IN_DEPOT : byTransfer;
        };
        return new SavingsPlanTerm(status, unbooked && run != RunState.SKIPPED, run);
    }
}
