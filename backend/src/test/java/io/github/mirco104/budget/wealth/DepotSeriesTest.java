package io.github.mirco104.budget.wealth;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.mirco104.budget.bankaccount.AccountBalance;
import io.github.mirco104.budget.bankaccount.AccountBalance.Statement;
import io.github.mirco104.budget.user.WealthLevel;
import io.github.mirco104.budget.wealth.DepotSeries.Booking;
import io.github.mirco104.budget.wealth.Holdings.Trade;
import io.github.mirco104.budget.wealth.Holdings.TradeKind;
import io.github.mirco104.budget.wealth.Valuation.Price;
import io.github.mirco104.budget.wealth.WealthHistory.AssetSeries;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

/** R75, R76: the value of a depot from its total values or its trades, and what counts as paid in. */
class DepotSeriesTest {

    private static LocalDate d(String date) {
        return LocalDate.parse(date);
    }

    private static BigDecimal b(String value) {
        return new BigDecimal(value);
    }

    private static DepotSeries depot(WealthLevel level, List<Trade> trades, List<Price> prices, List<Statement> totals,
            List<AccountBalance.Statement> statements, List<Booking> bookings) {
        return new DepotSeries(level, trades.stream().map(Trade::date).toList(), List.of(new AssetSeries(trades, prices)),
                totals, statements, bookings, true);
    }

    private static BigDecimal paidIn(DepotSeries depot, String day) {
        return depot.payments().stream().filter(f -> !f.date().isAfter(d(day))).map(PeriodReturn.Flow::amount)
                .reduce(depot.opening(), BigDecimal::add);
    }

    private static BigDecimal performance(DepotSeries depot, String day) {
        return depot.valueOn(d(day)).subtract(paidIn(depot, day));
    }

    @Test
    void theTotalCountsWithTheBookingsAfterItAndOnlyTransfersArePaidIn() {
        DepotSeries depot = depot(WealthLevel.TOTAL, List.of(), List.of(),
                List.of(new Statement(d("2026-01-01"), b("1000")), new Statement(d("2026-03-01"), b("1700"))), List.of(),
                List.of(new Booking(d("2025-12-15"), b("300"), true), new Booking(d("2026-01-01"), b("50"), true),
                        new Booking(d("2026-02-01"), b("500"), true), new Booking(d("2026-02-10"), b("20"), false)));

        // Before the first total only the cash
        assertThat(depot.valueOn(d("2025-12-31"))).isEqualByComparingTo("300");
        assertThat(paidIn(depot, "2025-12-31")).isEqualByComparingTo("300");
        // The first total is paid in as it stands; the booking of its day is part of it
        assertThat(depot.valueOn(d("2026-01-01"))).isEqualByComparingTo("1000");
        assertThat(paidIn(depot, "2026-01-31")).isEqualByComparingTo("1000");
        assertThat(depot.valueOn(d("2026-02-28"))).isEqualByComparingTo("1520");
        assertThat(paidIn(depot, "2026-02-28")).isEqualByComparingTo("1500");
        // The next total is performance
        assertThat(depot.valueOn(d("2026-03-01"))).isEqualByComparingTo("1700");
        assertThat(paidIn(depot, "2026-03-01")).isEqualByComparingTo("1500");
    }

    private static final List<Trade> TRADES = List.of(new Trade(d("2026-02-10"), TradeKind.HOLDING, b("10"), b("100"), b("0")));
    private static final List<Price> PRICES = List.of(new Price(d("2026-02-10"), b("120")));
    private static final List<Statement> TOTALS = List.of(new Statement(d("2026-01-01"), b("1000")), new Statement(d("2026-03-01"), b("1500")));

    @Test
    void withHoldingsOrTradesTheFirstTradeEndsTheTotalForGood() {
        for (WealthLevel level : List.of(WealthLevel.HOLDINGS, WealthLevel.TRADES)) {
            DepotSeries depot = depot(level, TRADES, PRICES, TOTALS, List.of(), List.of());
            assertThat(depot.totalCounts(d("2025-12-31"))).isFalse();
            assertThat(depot.totalCounts(d("2026-02-09"))).isTrue();
            assertThat(depot.totalCounts(d("2026-02-10"))).isFalse();
            assertThat(depot.totalCounts(d("2026-03-01"))).isFalse();
            assertThat(depot.valueOn(d("2026-03-01"))).isEqualByComparingTo("1200");
        }
    }

    @Test
    void withTotalsTheYoungerEntryCountsAndOnTheSameDayTheTotal() {
        DepotSeries depot = depot(WealthLevel.TOTAL, TRADES, PRICES, TOTALS, List.of(), List.of());
        assertThat(depot.totalCounts(d("2026-02-09"))).isTrue();
        assertThat(depot.totalCounts(d("2026-02-10"))).isFalse();
        assertThat(depot.totalCounts(d("2026-03-01"))).isTrue();

        DepotSeries sameDay = depot(WealthLevel.TOTAL, TRADES, PRICES, List.of(new Statement(d("2026-02-10"), b("900"))), List.of(), List.of());
        assertThat(sameDay.valueOn(d("2026-02-10"))).isEqualByComparingTo("900");
    }

    @Test
    void aChangeOfTheBasisIsPaidInAndNeverPerformance() {
        DepotSeries depot = depot(WealthLevel.TOTAL, TRADES, PRICES, TOTALS, List.of(), List.of());

        // 1000 to 1200 by the holding, 1200 to 1500 by the next total
        assertThat(paidIn(depot, "2026-02-10")).isEqualByComparingTo("1200");
        assertThat(paidIn(depot, "2026-03-01")).isEqualByComparingTo("1500");
        assertThat(performance(depot, "2026-12-31")).isEqualByComparingTo("0");
    }

    @Test
    void thePerformanceBeforeAChangeStaysAndTheMoneyOfABuyDoesNotDisturbIt() {
        DepotSeries depot = depot(WealthLevel.TRADES,
                List.of(new Trade(d("2026-02-10"), TradeKind.BUY, b("5"), b("100"), b("0"))),
                List.of(new Price(d("2026-02-10"), b("100"))),
                List.of(new Statement(d("2026-01-01"), b("1000")), new Statement(d("2026-02-01"), b("1100"))),
                List.of(new AccountBalance.Statement(d("2026-01-31"), b("700"))),
                List.of(new Booking(d("2026-02-10"), b("-500"), true)));

        assertThat(performance(depot, "2026-02-09")).isEqualByComparingTo("100");
        // 5 x 100 and the cash 700 - 500
        assertThat(depot.valueOn(d("2026-02-10"))).isEqualByComparingTo("700");
        assertThat(performance(depot, "2026-02-10")).isEqualByComparingTo("100");
    }

    /** R75, R76: a confirmed value is passive only while the holdings give the value of its day. */
    @Test
    void aConfirmedValueCountsWhereTheHoldingsDoNot() {
        DepotSeries.Entry confirmed = new DepotSeries.Entry(new Statement(d("2026-12-01"), b("900")), true);
        DepotSeries.Entry older = new DepotSeries.Entry(new Statement(d("2026-11-25"), b("700")), false);
        DepotSeries.Entry later = new DepotSeries.Entry(new Statement(d("2026-12-05"), b("900")), true);
        List<LocalDate> bought = List.of(d("2026-11-01"));

        assertThat(DepotSeries.counting(List.of(confirmed), bought)).isEmpty();
        assertThat(DepotSeries.counting(List.of(later, confirmed, older), bought))
                .containsExactly(older.value(), confirmed.value(), later.value());
        // A trade after the older total: the holdings give the value again
        assertThat(DepotSeries.counting(List.of(older, confirmed), List.of(d("2026-11-01"), d("2026-11-28"))))
                .containsExactly(older.value());
        // No trade up to its day
        assertThat(DepotSeries.counting(List.of(confirmed), List.of())).containsExactly(confirmed.value());
        assertThat(DepotSeries.counting(List.of(confirmed), List.of(d("2026-12-02")))).containsExactly(confirmed.value());
    }

    @Test
    void anUnselectedAccountLeavesOnlyTheSelectedAssets() {
        DepotSeries depot = new DepotSeries(WealthLevel.HOLDINGS, List.of(d("2026-02-10")),
                List.of(new AssetSeries(TRADES, PRICES)), TOTALS, List.of(),
                List.of(new Booking(d("2026-01-15"), b("50"), true)), false);

        assertThat(depot.valueOn(d("2026-02-09"))).isEqualByComparingTo("0");
        assertThat(paidIn(depot, "2026-02-09")).isEqualByComparingTo("0");
        assertThat(depot.valueOn(d("2026-02-10"))).isEqualByComparingTo("1200");
    }

    /** R63 (decision 150): cash before the first balance is counted back; it was there from the start and is no jump. */
    @Test
    void theCashIsCountedBackAndCountsAsPaidInFromTheStart() {
        DepotSeries depot = depot(WealthLevel.HOLDINGS, TRADES, PRICES, List.of(new Statement(d("2026-05-01"), b("1500"))),
                List.of(new AccountBalance.Statement(d("2026-03-31"), b("300")),
                        new AccountBalance.Statement(d("2026-04-30"), b("360"))),
                List.of(new Booking(d("2026-01-15"), b("50"), true), new Booking(d("2026-04-10"), b("20"), true)));

        assertThat(depot.firstDay()).isEqualTo(d("2026-01-15"));
        assertThat(depot.opening()).isEqualByComparingTo("250");
        assertThat(depot.valueOn(d("2025-12-31"))).isEqualByComparingTo("250");
        assertThat(depot.valueOn(d("2026-02-09"))).isEqualByComparingTo("300");
        // The gap of 40 between both balances lies right after the older one and is paid in, no performance
        assertThat(depot.valueOn(d("2026-04-01"))).isEqualByComparingTo("1540");
        assertThat(depot.valueOn(d("2026-04-30"))).isEqualByComparingTo("1560");
        for (String day : List.of("2025-12-31", "2026-02-09", "2026-03-31", "2026-04-05", "2026-04-30", "2026-12-31")) {
            BigDecimal gain = d(day).isBefore(d("2026-02-10")) ? b("0") : b("200");
            assertThat(performance(depot, day)).as(day).isEqualByComparingTo(gain);
        }
    }

    /** R63 (decision 153): money that went into the holdings leaves the cash on their day and is no performance. */
    @Test
    void theCashOfTheHoldingsIsNeverCountedBackBelowZero() {
        for (WealthLevel level : List.of(WealthLevel.HOLDINGS, WealthLevel.TRADES)) {
            DepotSeries depot = depot(level, TRADES, PRICES, List.of(new Statement(d("2026-05-01"), b("1230"))),
                    List.of(new AccountBalance.Statement(d("2026-02-10"), b("30"), AccountBalance.Holdings.SAME_DAY)),
                    List.of(new Booking(d("2026-01-15"), b("900"), true), new Booking(d("2026-02-10"), b("130"), true)));

            assertThat(depot.opening()).isEqualByComparingTo("0");
            assertThat(depot.valueOn(d("2026-02-09"))).isEqualByComparingTo("900");
            assertThat(paidIn(depot, "2026-02-09")).isEqualByComparingTo("900");
            // 10 x 120 and 30 cash; paid in 10 x 100 and 30
            assertThat(depot.valueOn(d("2026-02-10"))).isEqualByComparingTo("1230");
            assertThat(performance(depot, "2026-02-10")).isEqualByComparingTo("200");
        }
    }

    @Test
    void theHistoryAddsTheOpeningToWhatWasPaidIn() {
        DepotSeries depot = depot(WealthLevel.HOLDINGS, TRADES, PRICES, List.of(new Statement(d("2026-05-01"), b("1500"))),
                List.of(new AccountBalance.Statement(d("2026-03-31"), b("300"))), List.of());

        WealthHistory.Point point = WealthHistory.points(List.of(d("2026-01-31")), List.of(depot), List.of(), List.of(),
                java.util.Map.of(), false).get(0);
        assertThat(point.value()).isEqualByComparingTo("300");
        assertThat(point.paidIn()).isEqualByComparingTo("300");
    }

    /** R109: a booking entered after the total of its day counts; the money of a trade of its day is in the assets. */
    @Test
    void theOrderOfEnteringDecidesOnTheDayOfTheTotal() {
        Statement total = new Statement(d("2026-01-10"), b("1000"), AccountBalance.Holdings.NONE, 5);
        DepotSeries depot = depot(WealthLevel.TOTAL, List.of(), List.of(), List.of(total), List.of(), List.of(
                new Booking(new AccountBalance.Entry(d("2026-01-10"), b("100"), 4), true, false),
                new Booking(new AccountBalance.Entry(d("2026-01-10"), b("250"), 6), true, false),
                new Booking(new AccountBalance.Entry(d("2026-01-10"), b("-250"), 7), true, true)));

        assertThat(depot.valueOn(d("2026-01-10"))).isEqualByComparingTo("1250");
        assertThat(depot.valueOn(d("2026-01-11"))).isEqualByComparingTo("1250");
    }
}
