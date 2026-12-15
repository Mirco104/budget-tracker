package io.github.mirco104.budget.reserve;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.mirco104.budget.reserve.ReserveRates.Flow;
import io.github.mirco104.budget.reserve.ReserveRates.Month;
import io.github.mirco104.budget.reserve.ReserveRates.Payment;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** R52, R53: the automatic rates into a reserve and the silent transfers out of it. */
class ReserveRatesTest {

    private static List<Month> months(String from, int count, String monthly, String amount) {
        List<Month> result = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            result.add(new Month(YearMonth.parse(from).plusMonths(i), new BigDecimal(monthly), new BigDecimal(amount)));
        }
        return result;
    }

    private static BigDecimal money(String value) {
        return new BigDecimal(value).setScale(2);
    }

    @Test
    void aRateEachMonthUntilThePaymentIsCovered() {
        ReserveRates.Result result = ReserveRates.plan(months("2026-01", 14, "50", "600"), Map.of(), List.of(),
                List.of());

        assertThat(result.rates()).hasSize(14);
        assertThat(result.rates().get(YearMonth.of(2026, 1))).isEqualTo(money("50"));
        assertThat(result.rates().get(YearMonth.of(2026, 12))).isEqualTo(money("50"));
        // Without a payment the stand reached 600: no more rates
        assertThat(result.rates().get(YearMonth.of(2027, 1))).isEqualTo(money("0"));
        assertThat(result.stand()).isEqualTo(money("600"));
    }

    @Test
    void thePaymentTakesWhatThePotHasAndTheRatesStartAgain() {
        List<Payment> payments = List.of(new Payment(7, LocalDate.of(2026, 3, 15), new BigDecimal("600")));
        ReserveRates.Result result = ReserveRates.plan(months("2026-01", 4, "50", "600"), Map.of(), List.of(),
                payments);

        // Three rates of 50 before the payment: the pot pays 150
        assertThat(result.silent()).containsEntry(7L, money("150"));
        assertThat(result.rates().get(YearMonth.of(2026, 4))).isEqualTo(money("50"));
        assertThat(result.stand()).isEqualTo(money("50"));
    }

    @Test
    void theLastRateOnlyFillsUpAndOtherTransfersCount() {
        // 580 moved in by hand before: the first rate fills up to 600, the next none
        List<Flow> flows = List.of(new Flow(LocalDate.of(2025, 12, 20), new BigDecimal("580")));
        ReserveRates.Result result = ReserveRates.plan(months("2026-01", 2, "50", "600"), Map.of(), flows,
                List.of());

        assertThat(result.rates().get(YearMonth.of(2026, 1))).isEqualTo(money("20"));
        assertThat(result.rates().get(YearMonth.of(2026, 2))).isEqualTo(money("0"));
    }

    @Test
    void aBookedOrDeletedRateStaysAsItIs() {
        // January was booked with 40 (changed by the user), February deleted (0): only March is new
        ReserveRates.Result result = ReserveRates.plan(months("2026-01", 3, "50", "600"),
                Map.of(YearMonth.of(2026, 1), new BigDecimal("40"), YearMonth.of(2026, 2), BigDecimal.ZERO),
                List.of(), List.of());

        assertThat(result.rates()).containsOnlyKeys(YearMonth.of(2026, 3));
        assertThat(result.stand()).isEqualTo(money("90"));
    }

    @Test
    void anEmptyPotPaysNothing() {
        List<Payment> payments = List.of(new Payment(3, LocalDate.of(2026, 1, 1), new BigDecimal("100")));
        ReserveRates.Result result = ReserveRates.plan(List.of(), Map.of(), List.of(), payments);

        assertThat(result.silent()).containsEntry(3L, money("0"));
    }
}
