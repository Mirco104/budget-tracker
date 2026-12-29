package io.github.mirco104.budget.plan;

import io.github.mirco104.budget.user.CurrentUser;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;

/**
 * P6: makes the due automatic entries before a page reads bookings or balances; every such page calls it, or it would
 * show old figures until another page was opened. A page loads several of them at the same time, so the requests of one
 * user wait for each other here: nothing in the database keeps a silent transfer (R53) from being booked twice. Should
 * a second instance of the app enter the same term, the unique term (item_key, term_date) rejects it and rolls its
 * transaction back. That request has nothing left to do, so it goes on instead of failing with 500.
 */
@Component
public class DueEntries {

    private static final Logger LOG = LoggerFactory.getLogger(DueEntries.class);

    // One lock per user would grow for ever; a few users sharing one only wait a moment
    private static final Object[] LOCKS = Stream.generate(Object::new).limit(64).toArray();

    private final TermService termService;
    private final io.github.mirco104.budget.reserve.ReserveSync reserveSync;
    private final io.github.mirco104.budget.reserve.PotTakeOver potTakeOver;
    private final CurrentUser currentUser;

    public DueEntries(TermService termService, io.github.mirco104.budget.reserve.ReserveSync reserveSync,
            io.github.mirco104.budget.reserve.PotTakeOver potTakeOver, CurrentUser currentUser) {
        this.termService = termService;
        this.reserveSync = reserveSync;
        this.potTakeOver = potTakeOver;
        this.currentUser = currentUser;
    }

    public void enter() {
        synchronized (LOCKS[Math.floorMod(currentUser.details().id(), LOCKS.length)]) {
            enterAlone();
        }
    }

    private void enterAlone() {
        try {
            termService.enterDue();
        } catch (DataIntegrityViolationException e) {
            LOG.info("Due automatic entries were entered by a parallel request: {}", e.getMostSpecificCause().getMessage());
        }
        // Decision E41: saving goals and reserves on a savings account become pots, once; before the silent transfers
        try {
            potTakeOver.run();
        } catch (DataIntegrityViolationException e) {
            LOG.info("Pots were taken over by a parallel request: {}", e.getMostSpecificCause().getMessage());
        }
        // R52, R53: the rates into the reserves and the silent transfers out of them, after the entries they may pay
        try {
            reserveSync.sync();
        } catch (DataIntegrityViolationException e) {
            LOG.info("Reserve rates were booked by a parallel request: {}", e.getMostSpecificCause().getMessage());
        }
    }
}
