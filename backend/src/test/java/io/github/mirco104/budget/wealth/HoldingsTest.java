package io.github.mirco104.budget.wealth;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.mirco104.budget.wealth.Holdings.Trade;
import io.github.mirco104.budget.wealth.Holdings.TradeKind;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

/** R60: holding, cost at average cost and the realized result of a sale. */
class HoldingsTest {

    private static Trade trade(String date, TradeKind kind, String units, String price, String fee) {
        return new Trade(LocalDate.parse(date), kind, new BigDecimal(units), new BigDecimal(price), new BigDecimal(fee));
    }

    @Test
    void feesRaiseTheCostOfABuy() {
        Holdings h = Holdings.of(List.of(
                trade("2026-01-05", TradeKind.BUY, "10", "100", "1"),
                trade("2026-02-05", TradeKind.BUY, "10", "120", "0")), LocalDate.parse("2026-12-31"));

        assertThat(h.units()).isEqualByComparingTo("20");
        assertThat(h.cost()).isEqualByComparingTo("2201.00");
        assertThat(h.averagePrice()).isEqualByComparingTo("110.05");
    }

    @Test
    void aSaleLowersTheCostInProportionToTheUnitsSold() {
        Holdings h = Holdings.of(List.of(
                trade("2026-01-05", TradeKind.BUY, "10", "100", "1"),
                trade("2026-02-05", TradeKind.BUY, "10", "120", "0"),
                trade("2026-03-05", TradeKind.SELL, "5", "130", "1")), LocalDate.parse("2026-12-31"));

        assertThat(h.units()).isEqualByComparingTo("15");
        assertThat(h.cost()).isEqualByComparingTo("1650.75");
        // Proceeds 5 x 130 - 1 = 649, cost of the units sold 550.25
        assertThat(h.realized()).isEqualByComparingTo("98.75");
    }

    @Test
    void anOpeningHoldingCountsAsCostWithoutFee() {
        Holdings h = Holdings.of(List.of(trade("2026-01-01", TradeKind.OPENING, "118.1", "81.71", "0")),
                LocalDate.parse("2026-12-31"));

        assertThat(h.units()).isEqualByComparingTo("118.1");
        assertThat(h.cost()).isEqualByComparingTo("9649.95");
    }

    @Test
    void onlyTradesUpToTheDayCount() {
        Holdings h = Holdings.of(List.of(
                trade("2026-01-05", TradeKind.BUY, "10", "100", "0"),
                trade("2026-06-05", TradeKind.BUY, "10", "120", "0")), LocalDate.parse("2026-03-31"));

        assertThat(h.units()).isEqualByComparingTo("10");
        assertThat(h.cost()).isEqualByComparingTo("1000.00");
    }

    @Test
    void sellingEverythingLeavesNoCost() {
        Holdings h = Holdings.of(List.of(
                trade("2026-01-05", TradeKind.BUY, "0.0421", "50000", "0"),
                trade("2026-02-05", TradeKind.SELL, "0.0421", "60000", "0")), LocalDate.parse("2026-12-31"));

        assertThat(h.units()).isEqualByComparingTo("0");
        assertThat(h.cost()).isEqualByComparingTo("0");
        assertThat(h.averagePrice()).isNull();
        assertThat(h.realized()).isEqualByComparingTo("421.00");
    }
}
