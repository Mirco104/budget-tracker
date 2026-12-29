package io.github.mirco104.budget.closing;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.mirco104.budget.closing.LeftoverCalculator.Move;
import io.github.mirco104.budget.closing.LeftoverCalculator.Part;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;

/** R95, decision 186. */
class LeftoverCalculatorTest {

    private static final long GOAL = 1;
    private static final long OTHER = 2;

    @Test
    void nothingMovedIsAllMissing() {
        assertThat(missing("1000")).containsExactly(part(null, "1000"));
        assertThat(missing("-50")).containsExactly(part(null, "-50"));
        assertThat(missing("0")).isEmpty();
    }

    @Test
    void onlyTheDifferenceIsMissing() {
        assertThat(missing("1000", move(GOAL, "1000"))).isEmpty();
        assertThat(missing("1100", move(GOAL, "1000"))).containsExactly(part(null, "100"));
        assertThat(missing("900", move(GOAL, "1000"))).containsExactly(part(null, "-100"));
        assertThat(missing("-50", move(GOAL, "-50"))).isEmpty();
    }

    @Test
    void moneyOnAnotherAccountComesFromThere() {
        assertThat(missing("1000", move(OTHER, "1000"))).containsExactly(part(OTHER, "1000"));
        assertThat(missing("900", move(OTHER, "1000"))).containsExactly(part(OTHER, "900"));
        assertThat(missing("1100", move(OTHER, "1000"))).containsExactly(part(OTHER, "1000"), part(null, "100"));
        assertThat(missing("1000", move(OTHER, "1000"), move(OTHER, "-1000"), move(GOAL, "1000"))).isEmpty();
    }

    @Test
    void moneyOutsideTheAppIsNotAskedFor() {
        assertThat(missing("1000", move(null, "1000"))).isEmpty();
        assertThat(missing("1100", move(null, "1000"))).containsExactly(part(null, "100"));
    }

    private static List<Part> missing(String leftover, Move... moves) {
        return LeftoverCalculator.missing(new BigDecimal(leftover), GOAL, List.of(moves));
    }

    private static Move move(Long account, String amount) {
        return new Move(account, new BigDecimal(amount));
    }

    private static Part part(Long heldOn, String amount) {
        return new Part(heldOn, new BigDecimal(amount));
    }
}
