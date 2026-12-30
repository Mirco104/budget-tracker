package io.github.mirco104.budget.wealth;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.mirco104.budget.wealth.Valuation.Price;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

/** R61: a price by hand is valid also with automatic prices, until the next automatic one. */
class PriceMergeTest {

    private static Price price(String date, String price) {
        return new Price(LocalDate.parse(date), new BigDecimal(price));
    }

    @Test
    void aPriceByHandBetweenTwoAutomaticOnesCountsUntilTheNext() {
        List<Price> merged = Valuation.merge(
                List.of(price("2026-12-01", "100"), price("2026-12-10", "110")),
                List.of(price("2026-12-05", "104")));

        assertThat(Valuation.priceOn(merged, LocalDate.parse("2026-12-07")).price()).isEqualByComparingTo("104");
        assertThat(Valuation.priceOn(merged, LocalDate.parse("2026-12-10")).price()).isEqualByComparingTo("110");
    }

    @Test
    void onTheSameDayThePriceByHandWins() {
        List<Price> merged = Valuation.merge(List.of(price("2026-12-10", "110")), List.of(price("2026-12-10", "109")));

        assertThat(merged).hasSize(1);
        assertThat(merged.get(0).price()).isEqualByComparingTo("109");
    }
}
