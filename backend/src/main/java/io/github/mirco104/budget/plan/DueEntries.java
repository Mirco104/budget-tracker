package io.github.mirco104.budget.plan;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;

/**
 * P6: makes the due automatic entries before a page reads bookings. The pages Transaktionen and Erwartet load bookings
 * and terms at the same time, so two requests can enter the same term at once; the unique term (item_key, term_date)
 * then rejects the second one and rolls its transaction back. That request has nothing left to do, so it goes on
 * instead of failing with 500 (found in the night run of 14.11.2026).
 */
@Component
public class DueEntries {

    private static final Logger LOG = LoggerFactory.getLogger(DueEntries.class);

    private final TermService termService;
    private final io.github.mirco104.budget.reserve.ReserveSync reserveSync;
    private final io.github.mirco104.budget.reserve.PotTakeOver potTakeOver;

    public DueEntries(TermService termService, io.github.mirco104.budget.reserve.ReserveSync reserveSync,
            io.github.mirco104.budget.reserve.PotTakeOver potTakeOver) {
        this.termService = termService;
        this.reserveSync = reserveSync;
        this.potTakeOver = potTakeOver;
    }

    public void enter() {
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
