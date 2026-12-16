package io.github.mirco104.budget.wealth;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

/** R55, R68: net worth and the value of a real asset or a debt on a day. */
class NetWorthTest {

    @Test
    void accountsPlusDepotsPlusRealAssetsMinusDebts() {
        NetWorth net = NetWorth.of(new BigDecimal("10971.15"), new BigDecimal("29982.40"), new BigDecimal("254000"),
                new BigDecimal("168400"));

        assertThat(net.total()).isEqualByComparingTo("126553.55");
    }

    @Test
    void anItemIsWorthItsLastValueOnOrBeforeTheDay() {
        List<NetWorth.Value> values = List.of(
                new NetWorth.Value(LocalDate.parse("2026-01-01"), new BigDecimal("236000")),
                new NetWorth.Value(LocalDate.parse("2026-06-01"), new BigDecimal("240000")));

        assertThat(NetWorth.valueOn(values, LocalDate.parse("2026-05-31"))).isEqualByComparingTo("236000");
        assertThat(NetWorth.valueOn(values, LocalDate.parse("2026-12-14"))).isEqualByComparingTo("240000");
        assertThat(NetWorth.valueOn(values, LocalDate.parse("2025-12-31"))).isEqualByComparingTo("0");
    }
}
