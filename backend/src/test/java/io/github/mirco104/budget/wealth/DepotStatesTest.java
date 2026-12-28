package io.github.mirco104.budget.wealth;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.mirco104.budget.user.WealthLevel;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

/** R78: whether a depot still needs its state of the month. */
class DepotStatesTest {

    private static final LocalDate TODAY = LocalDate.parse("2026-12-28");

    private static DepotStates of(WealthLevel level, String... dates) {
        List<LocalDate> states = Arrays.stream(dates).map(d -> d == null ? null : LocalDate.parse(d)).toList();
        return DepotStates.of(level, states, TODAY);
    }

    @Test
    void aDepotWithoutAStateThisMonthIsDue() {
        assertThat(of(WealthLevel.HOLDINGS, "2026-12-01", "2026-11-30")).isEqualTo(new DepotStates(true, LocalDate.parse("2026-11-30")));
        assertThat(of(WealthLevel.TOTAL, "2026-12-01", null)).isEqualTo(new DepotStates(true, null));
    }

    @Test
    void withAllStatesOfTheMonthNothingIsDue() {
        assertThat(of(WealthLevel.TOTAL, "2026-12-01", "2026-12-15")).isEqualTo(new DepotStates(false, LocalDate.parse("2026-12-15")));
    }

    @Test
    void withTradesOrWithoutDepotsNothingIsDue() {
        assertThat(of(WealthLevel.TRADES, "2026-10-01").due()).isFalse();
        assertThat(of(WealthLevel.HOLDINGS)).isEqualTo(new DepotStates(false, null));
    }
}
