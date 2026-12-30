package io.github.mirco104.budget.plan;

import io.github.mirco104.budget.pot.PotConversion;
import io.github.mirco104.budget.user.CurrentUser;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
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

    private final Set<Long> takenOver = ConcurrentHashMap.newKeySet();
    private final TermService termService;
    private final PotConversion potConversion;
    private final CurrentUser currentUser;

    public DueEntries(TermService termService, PotConversion potConversion, CurrentUser currentUser) {
        this.termService = termService;
        this.potConversion = potConversion;
        this.currentUser = currentUser;
    }

    public void enter() {
        locked(() -> {
            enterAlone();
            return null;
        });
    }

    /** Runs something the user must not do twice at the same time; called outside of a transaction. */
    public <T> T locked(Supplier<T> action) {
        synchronized (LOCKS[Math.floorMod(currentUser.details().id(), LOCKS.length)]) {
            return action.get();
        }
    }

    /**
     * R97: the take-over before the first request of the user after a start, whatever it does (TakeOverInterceptor).
     * Later there is nothing to take over, so it asks the database only once.
     */
    public void takeOver() {
        Long user = currentUser.details().id();
        if (!takenOver.contains(user)) {
            locked(() -> {
                if (!takenOver.contains(user) && convert() == TakeOver.DONE) {
                    takenOver.add(user);
                }
                return null;
            });
        }
    }

    private enum TakeOver {
        DONE, BY_ANOTHER_REQUEST, FAILED
    }

    /**
     * Decision 234: a take-over that fails must not lock the user out of the whole app. Its transaction is rolled back,
     * so nothing is half done, and the next request tries again. The log has the place of the error, but no message, which
     * could contain data of the user.
     */
    private TakeOver convert() {
        try {
            potConversion.run();
            return TakeOver.DONE;
        } catch (DataIntegrityViolationException e) {
            LOG.info("The saving goals were taken over by a parallel request: {}", e.getMostSpecificCause().getMessage());
            return TakeOver.BY_ANOTHER_REQUEST;
        } catch (RuntimeException e) {
            LOG.error("The saving goals could not be taken over, the next request tries again: {} at {}",
                    e.getClass().getName(), Stream.of(e.getStackTrace())
                            .filter(line -> line.getClassName().startsWith("io.github.mirco104")).findFirst().orElse(null));
            return TakeOver.FAILED;
        }
    }

    private void enterAlone() {
        // R97: before the due entries, which the remembered stands do not contain
        if (convert() == TakeOver.FAILED) {
            // They would change the calculated stand the difference is worked out from, so they wait too
            return;
        }
        try {
            termService.enterDue();
        } catch (DataIntegrityViolationException e) {
            LOG.info("Due automatic entries were entered by a parallel request: {}", e.getMostSpecificCause().getMessage());
        }
    }
}
