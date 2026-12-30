package io.github.mirco104.budget.wealth;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.mirco104.budget.wealth.Valuation.Price;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

/** R60, R61: the value on a day is the holding times the last price on or before that day. */
class ValuationTest {

    private static Price price(String date, String price) {
        return new Price(LocalDate.parse(date), new BigDecimal(price));
    }

    private static final List<Price> PRICES = List.of(
            price("2026-12-01", "100.00"), price("2026-12-10", "103.20"), price("2026-12-12", "101.10"));

    @Test
    void takesTheLastPriceOnOrBeforeTheDay() {
        assertThat(Valuation.priceOn(PRICES, LocalDate.parse("2026-12-11")).price()).isEqualByComparingTo("103.20");
        assertThat(Valuation.priceOn(PRICES, LocalDate.parse("2026-12-12")).price()).isEqualByComparingTo("101.10");
        assertThat(Valuation.priceOn(PRICES, LocalDate.parse("2026-11-30"))).isNull();
    }

    @Test
    void theValueIsUnitsTimesPriceRounded() {
        assertThat(Valuation.value(new BigDecimal("132.4"), PRICES, LocalDate.parse("2026-12-14")))
                .isEqualByComparingTo("13385.64");
        assertThat(Valuation.value(new BigDecimal("0.0421"), List.of(price("2026-12-14", "82000")),
                LocalDate.parse("2026-12-14"))).isEqualByComparingTo("3452.20");
    }

    @Test
    void withoutAPriceThereIsNoValue() {
        assertThat(Valuation.value(BigDecimal.TEN, List.of(), LocalDate.parse("2026-12-14"))).isNull();
    }
}
