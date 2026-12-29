package io.github.mirco104.budget.plan;

import io.github.mirco104.budget.pot.PotConversion;
import io.github.mirco104.budget.user.CurrentUser;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;

/**
 * P6: makes the due automatic entries before a page reads bookings or balances; every such page calls it, or it would
 * show old figures until another page was opened. A page loads several of them at the same time, so the requests of one
 * user wait for each other here, also for the take-over of the saving goals (R97), which must happen once. Should
 * a second instance of the app enter the same term, the unique term (item_key, term_date) rejects it and rolls its
 * transaction back. That request has nothing left to do, so it goes on instead of failing with 500.
 */
@Component
public class DueEntries {

    private static final Logger LOG = LoggerFactory.getLogger(DueEntries.class);

    // One lock per user would grow for ever; a few users sharing one only wait a moment
    private static final Object[] LOCKS = Stream.generate(Object::new).limit(64).toArray();

    private final TermService termService;
    private final PotConversion potConversion;
    private final CurrentUser currentUser;

    public DueEntries(TermService termService, PotConversion potConversion, CurrentUser currentUser) {
        this.termService = termService;
        this.potConversion = potConversion;
        this.currentUser = currentUser;
    }

    public void enter() {
        synchronized (LOCKS[Math.floorMod(currentUser.details().id(), LOCKS.length)]) {
            enterAlone();
        }
    }

    private void enterAlone() {
        // R97: before the due entries, which the remembered stands do not contain
        try {
            potConversion.run();
        } catch (DataIntegrityViolationException e) {
            LOG.info("The saving goals were taken over by a parallel request: {}", e.getMostSpecificCause().getMessage());
        }
        try {
            termService.enterDue();
        } catch (DataIntegrityViolationException e) {
            LOG.info("Due automatic entries were entered by a parallel request: {}", e.getMostSpecificCause().getMessage());
        }
    }
}
