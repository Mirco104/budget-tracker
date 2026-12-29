package io.github.mirco104.budget.wealth;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.mirco104.budget.wealth.Holdings.Trade;
import io.github.mirco104.budget.wealth.Holdings.TradeKind;
import io.github.mirco104.budget.wealth.NetWorth.Value;
import io.github.mirco104.budget.wealth.Valuation.Price;
import io.github.mirco104.budget.wealth.WealthHistory.AssetSeries;
import io.github.mirco104.budget.wealth.WealthHistory.Point;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** R63: the selection at month ends and today, with what was paid in; real assets step, debts can be taken off. */
class WealthHistoryTest {

    private static LocalDate d(String date) {
        return LocalDate.parse(date);
    }

    private static BigDecimal b(String value) {
        return new BigDecimal(value);
    }

    @Test
    void theDaysAreTheStartTheMonthEndsAndToday() {
        assertThat(WealthHistory.days(d("2026-10-15"), d("2026-12-16")))
                .containsExactly(d("2026-10-15"), d("2026-10-31"), d("2026-11-30"), d("2026-12-16"));
    }

    @Test
    void assetsAtTheirPriceAndPaidInAsTheMoneyOfTheirTrades() {
        AssetSeries etf = new AssetSeries(
                List.of(new Trade(d("2026-10-01"), TradeKind.BUY, b("10"), b("100"), b("1")),
                        new Trade(d("2026-11-10"), TradeKind.SELL, b("5"), b("120"), b("0"))),
                List.of(new Price(d("2026-10-01"), b("100")), new Price(d("2026-11-10"), b("120"))));

        List<Point> points = WealthHistory.points(List.of(d("2026-10-31"), d("2026-11-30")), List.of(etf), List.of(),
                List.of(), Map.of(), false);

        assertThat(points.get(0).value()).isEqualByComparingTo("1000.00");
        assertThat(points.get(0).paidIn()).isEqualByComparingTo("1001.00");
        assertThat(points.get(1).value()).isEqualByComparingTo("600.00");
        assertThat(points.get(1).paidIn()).isEqualByComparingTo("401.00");
    }

    @Test
    void aRealAssetStepsAndItsFirstValueInThePeriodIsPaidIn() {
        List<Value> house = List.of(new Value(d("2026-01-01"), b("200000")), new Value(d("2026-11-15"), b("210000")));

        List<Point> points = WealthHistory.points(List.of(d("2026-10-31"), d("2026-11-30")), List.of(), List.of(house),
                List.of(), Map.of(), false);

        assertThat(points.get(0).value()).isEqualByComparingTo("200000.00");
        assertThat(points.get(1).value()).isEqualByComparingTo("210000.00");
        assertThat(points.get(1).paidIn()).isEqualByComparingTo("200000.00");
    }

    @Test
    void debtsAreTakenOffValueAndPaidInWhenAsked() {
        List<Value> loan = List.of(new Value(d("2026-01-01"), b("150000")), new Value(d("2026-11-01"), b("149000")));
        Map<LocalDate, BigDecimal> cash = Map.of(d("2026-10-31"), b("1000"), d("2026-11-30"), b("1200"));

        List<Point> points = WealthHistory.points(List.of(d("2026-10-31"), d("2026-11-30")), List.of(), List.of(),
                List.of(loan), cash, true);

        assertThat(points.get(0).value()).isEqualByComparingTo("-149000.00");
        assertThat(points.get(1).value()).isEqualByComparingTo("-147800.00");
        // Accounts are cash: paid in as they stand
        assertThat(points.get(1).paidIn()).isEqualByComparingTo("-147800.00");
    }

    @Test
    void theFlowsBesideTheAssetsAreTheStepsOfWhatAccountsAndRealAssetsPaidIn() {
        // R62 over the selection: a buy is a flow of the asset itself (exact date), not here; 500 more on the accounts
        // is paid in at the month end; the house gaining value is no flow, a real asset appearing is one
        AssetSeries etf = new AssetSeries(List.of(new Trade(d("2026-11-10"), TradeKind.BUY, b("5"), b("100"), b("0"))),
                List.of(new Price(d("2026-11-10"), b("100"))));
        List<Value> house = List.of(new Value(d("2026-01-01"), b("200000")), new Value(d("2026-11-15"), b("210000")));
        List<Value> car = List.of(new Value(d("2026-12-05"), b("9000")));
        List<LocalDate> days = List.of(d("2026-10-31"), d("2026-11-30"), d("2026-12-16"));
        List<Point> points = WealthHistory.points(days, List.of(etf), List.of(house, car), List.of(),
                Map.of(d("2026-10-31"), b("1000"), d("2026-11-30"), b("1500"), d("2026-12-16"), b("1500")), false);

        List<PeriodReturn.Flow> flows = WealthHistory.otherFlows(points, List.of(etf));

        assertThat(flows).extracting(PeriodReturn.Flow::date).containsExactly(d("2026-11-30"), d("2026-12-16"));
        assertThat(flows.get(0).amount()).isEqualByComparingTo("500.00");
        assertThat(flows.get(1).amount()).isEqualByComparingTo("9000.00");
    }

    /** R63 (decision 150): no period starts before the first entry. */
    @Test
    void aPeriodStartsAtTheFirstEntryAtTheEarliest() {
        LocalDate today = d("2026-12-16");
        assertThat(HistoryPeriod.Y1.from(today, d("2026-10-05"))).isEqualTo(d("2026-10-05"));
        assertThat(HistoryPeriod.Y1.from(today, d("2024-10-05"))).isEqualTo(d("2025-12-16"));
        assertThat(HistoryPeriod.MAX.from(today, d("2024-10-05"))).isEqualTo(d("2024-10-05"));
        assertThat(HistoryPeriod.MAX.from(today, today)).isEqualTo(today);
        assertThat(HistoryPeriod.M1.from(today, null)).isEqualTo(today);
        assertThat(HistoryPeriod.M1.from(today, today.plusDays(3))).isEqualTo(today);
    }
}
