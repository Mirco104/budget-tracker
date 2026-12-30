package io.github.mirco104.budget.wealth.identifier;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;

/**
 * The questions within a window (R108): the app stays below the limit of a free service. All kinds of questions share
 * one count, each kind has its own maximum. No Spring.
 */
final class RequestLimit {

    private final Duration window;
    private final Deque<Instant> asked = new ArrayDeque<>();

    RequestLimit(Duration window) {
        this.window = window;
    }

    /** True when fewer than max questions were asked within the window; this one counts then. */
    synchronized boolean take(Instant now, int max) {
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
