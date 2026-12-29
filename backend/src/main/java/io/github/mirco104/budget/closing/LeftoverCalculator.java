package io.github.mirco104.budget.closing;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** R95: what of an assigned leftover does not lie on the account of its goal yet, and where it lies. No Spring. */
public final class LeftoverCalculator {

    /** Money of the month that came to the account, negative what left it; accountId null outside the app. */
    public record Move(Long accountId, BigDecimal amount) {
    }

    /** What is to be moved; heldOn is the account it was moved to before, null for the everyday account. */
    public record Part(Long heldOn, BigDecimal amount) {
    }

    private LeftoverCalculator() {
    }

    /**
     * The parts missing on the account: first what was already moved to another account, then the rest from the everyday
     * account. That one is negative when more was moved than is left now, or for a month in the red.
     */
    public static List<Part> missing(BigDecimal leftover, long account, List<Move> moves) {
        Map<Long, BigDecimal> held = new LinkedHashMap<>();
        moves.forEach(m -> held.merge(m.accountId() == null ? 0L : m.accountId(), m.amount(), BigDecimal::add));
        BigDecimal missing = leftover.subtract(Objects.requireNonNullElse(held.remove(account), BigDecimal.ZERO));
        List<Part> parts = new ArrayList<>();
        for (Map.Entry<Long, BigDecimal> other : held.entrySet()) {
            BigDecimal part = other.getValue().min(missing);
            if (part.signum() > 0) {
                missing = missing.subtract(part);
                // Outside the app there is nothing to move it from
                if (other.getKey() != 0L) {
                    parts.add(new Part(other.getKey(), part));
                }
            }
        }
        if (missing.signum() != 0) {
            parts.add(new Part(null, missing));
        }
        return parts;
    }
}
