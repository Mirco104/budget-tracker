package io.github.mirco104.budget.wealth.identifier;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;

/** At most max questions within a window (R108): the app stays below the limit of a free service. No Spring. */
final class RequestLimit {

    private final int max;
    private final Duration window;
    private final Deque<Instant> asked = new ArrayDeque<>();

    RequestLimit(int max, Duration window) {
        this.max = max;
        this.window = window;
    }

    /** True when one more question is allowed now; it counts then. */
    synchronized boolean take(Instant now) {
        Instant start = now.minus(window);
        while (!asked.isEmpty() && !asked.peekFirst().isAfter(start)) {
            asked.removeFirst();
        }
        if (asked.size() >= max) {
            return false;
        }
        asked.addLast(now);
        return true;
    }
}
