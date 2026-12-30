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
        Holdings h = Holdings.of(List.of(trade("2026-01-01", TradeKind.HOLDING, "118.1", "81.71", "0")),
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

    // R72: a holding sets units and cost; it replaces everything before it

    @Test
    void aHoldingReplacesWhatWasBeforeAndLaterTradesGoOnFromIt() {
        List<Trade> trades = List.of(
                trade("2026-01-05", TradeKind.BUY, "10", "100", "1"),
                trade("2026-02-01", TradeKind.HOLDING, "12", "105", "0"),
                trade("2026-03-05", TradeKind.BUY, "3", "120", "0"),
                trade("2026-04-05", TradeKind.SELL, "5", "130", "0"));

        Holdings set = Holdings.of(trades, LocalDate.parse("2026-02-28"));
        assertThat(set.units()).isEqualByComparingTo("12");
        assertThat(set.cost()).isEqualByComparingTo("1260.00");
        Holdings later = Holdings.of(trades, LocalDate.parse("2026-12-31"));
        assertThat(later.units()).isEqualByComparingTo("10");
        // (1260 + 360) x 10 / 15
        assertThat(later.cost()).isEqualByComparingTo("1080.00");
    }

    @Test
    void onTheSameDayTheOrderOfEntryCounts() {
        Trade buy = trade("2026-02-01", TradeKind.BUY, "3", "120", "0");
        Trade holding = trade("2026-02-01", TradeKind.HOLDING, "12", "105", "0");

        assertThat(Holdings.of(List.of(buy, holding), LocalDate.MAX).units()).isEqualByComparingTo("12");
        assertThat(Holdings.of(List.of(holding, buy), LocalDate.MAX).units()).isEqualByComparingTo("15");
    }

    @Test
    void aHoldingOfZeroIsNoLongerInTheDepotAndRealizesNothing() {
        Holdings h = Holdings.of(List.of(
                trade("2026-01-05", TradeKind.BUY, "10", "100", "0"),
                trade("2026-02-01", TradeKind.HOLDING, "0", "0", "0")), LocalDate.MAX);

        assertThat(h.units()).isEqualByComparingTo("0");
        assertThat(h.cost()).isEqualByComparingTo("0");
        assertThat(h.realized()).isEqualByComparingTo("0");
    }

    @Test
    void aSaleMayNotExceedTheLastHolding() {
        Trade buy = trade("2026-01-05", TradeKind.BUY, "10", "100", "0");
        Trade holding = trade("2026-02-01", TradeKind.HOLDING, "4", "100", "0");

        assertThat(Holdings.negative(List.of(buy, holding, trade("2026-03-01", TradeKind.SELL, "5", "100", "0")))).isTrue();
        assertThat(Holdings.negative(List.of(buy, holding, trade("2026-03-01", TradeKind.SELL, "4", "100", "0")))).isFalse();
        // Within one day only its end counts
        assertThat(Holdings.negative(List.of(trade("2026-01-05", TradeKind.SELL, "2", "100", "0"), buy))).isFalse();
    }

    // R73: what a holding counts as paid in or out

    private static List<BigDecimal> payments(List<Valuation.Price> prices, Trade... trades) {
        return Holdings.payments(List.of(trades), prices).stream().map(PeriodReturn.Flow::amount).toList();
    }

    @Test
    void aHoldingWithMoreUnitsPaysInTheChangeOfTheCost() {
        assertThat(payments(List.of(), trade("2026-01-05", TradeKind.HOLDING, "10", "100", "0"),
                trade("2026-02-01", TradeKind.HOLDING, "12", "105", "0"),
                trade("2026-03-01", TradeKind.HOLDING, "12", "104", "0")))
                .usingComparatorForType(BigDecimal::compareTo, BigDecimal.class)
                .containsExactly(new BigDecimal("1000"), new BigDecimal("260"), new BigDecimal("-12"));
    }

    @Test
    void aHoldingWithFewerUnitsPaysThemOutAtThePriceOfTheDay() {
        Trade first = trade("2026-01-05", TradeKind.HOLDING, "10", "100", "0");
        Trade fewer = trade("2026-02-01", TradeKind.HOLDING, "7", "100", "0");

        assertThat(payments(List.of(new Valuation.Price(LocalDate.parse("2026-01-31"), new BigDecimal("120"))), first, fewer))
                .usingComparatorForType(BigDecimal::compareTo, BigDecimal.class)
                .containsExactly(new BigDecimal("1000"), new BigDecimal("-360"));
        // Without a price the average price before counts
        assertThat(payments(List.of(), first, fewer))
                .usingComparatorForType(BigDecimal::compareTo, BigDecimal.class)
                .containsExactly(new BigDecimal("1000"), new BigDecimal("-300"));
    }

    @Test
    void depotsAddUp() {
        Holdings a = Holdings.of(List.of(trade("2026-01-05", TradeKind.HOLDING, "10", "100", "0")), LocalDate.MAX);
        Holdings b = Holdings.of(List.of(trade("2026-02-05", TradeKind.HOLDING, "5", "130", "0")), LocalDate.MAX);

        Holdings sum = Holdings.sum(List.of(a, b));
        assertThat(sum.units()).isEqualByComparingTo("15");
        assertThat(sum.cost()).isEqualByComparingTo("1650.00");
        assertThat(sum.averagePrice()).isEqualByComparingTo("110.00");
    }

    @Test
    void theLastAveragePriceIsKnownAlsoWithoutUnits() {
        // R77
        List<Holdings.Trade> trades = List.of(
                new Holdings.Trade(LocalDate.parse("2026-01-01"), Holdings.TradeKind.BUY, new BigDecimal("3"), new BigDecimal("10"), new BigDecimal("1")),
                new Holdings.Trade(LocalDate.parse("2026-02-01"), Holdings.TradeKind.HOLDING, BigDecimal.ZERO, BigDecimal.ZERO, null),
                new Holdings.Trade(LocalDate.parse("2026-03-01"), Holdings.TradeKind.BUY, new BigDecimal("1"), new BigDecimal("99"), null));

        assertThat(Holdings.lastAverage(trades, LocalDate.parse("2025-12-31"))).isNull();
        assertThat(Holdings.lastAverage(trades, LocalDate.parse("2026-01-01"))).isEqualByComparingTo("10.333333333333");
        assertThat(Holdings.lastAverage(trades, LocalDate.parse("2026-02-01"))).isEqualByComparingTo("10.333333333333");
        assertThat(Holdings.lastAverage(trades, LocalDate.parse("2026-03-01"))).isEqualByComparingTo("99");
    }

    /** R77: reconciling to 0 by mistake replaces the holding of the day; its row still knows the average price. */
    @Test
    void theLastAverageIsAlsoThatOfAHoldingWithoutUnits() {
        LocalDate day = LocalDate.parse("2026-02-01");
        Holdings.Trade older = new Holdings.Trade(LocalDate.parse("2026-01-01"), Holdings.TradeKind.HOLDING,
                new BigDecimal("5"), new BigDecimal("10"), null);
        Holdings.Trade gone = new Holdings.Trade(day, Holdings.TradeKind.HOLDING, BigDecimal.ZERO, new BigDecimal("11"), null);

        assertThat(Holdings.lastAverage(List.of(gone), day)).isEqualByComparingTo("11");
        assertThat(Holdings.lastAverage(List.of(older, gone), day)).isEqualByComparingTo("11");
        Holdings.Trade unpriced = new Holdings.Trade(day, Holdings.TradeKind.HOLDING, BigDecimal.ZERO, BigDecimal.ZERO, null);
        assertThat(Holdings.lastAverage(List.of(older, unpriced), day)).isEqualByComparingTo("10");
    }
}
