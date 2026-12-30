package io.github.mirco104.budget.wealth.quote;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.mirco104.budget.wealth.Valuation.Price;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Decision 128: which prices of the history are stored before the first price of the quote source. */
class HistoryMergeTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 19);

    private static Price price(LocalDate day, String value) {
        return new Price(day, new BigDecimal(value));
    }

    /** One price a day from the first to the last day, all the same value. */
    private static List<Price> daily(LocalDate from, LocalDate to, String value) {
        List<Price> prices = new ArrayList<>();
        for (LocalDate d = from; !d.isAfter(to); d = d.plusDays(1)) {
            prices.add(price(d, value));
        }
        return prices;
    }

    private static List<Price> weekly(LocalDate from, LocalDate to, String value) {
        List<Price> prices = new ArrayList<>();
        for (LocalDate d = from; !d.isAfter(to); d = d.plusWeeks(1)) {
            prices.add(price(d, value));
        }
        return prices;
    }

    @Test
    void takesDailyPricesBeforeTheSeamAndWeeklyPricesBeforeTheDailyOnes() {
        List<Price> daily = daily(TODAY.minusDays(719), TODAY, "100");
        List<Price> weekly = weekly(TODAY.minusYears(12), TODAY, "90");
        LocalDate seam = TODAY.minusDays(3);

        List<Price> merged = HistoryMerge.merge(daily, weekly, seam, new BigDecimal("100"), TODAY);

        assertThat(merged).allMatch(p -> p.date().isBefore(seam));
        assertThat(merged).allMatch(p -> !p.date().isBefore(TODAY.minusYears(10)));
        // daily from its first day up to the day before the seam
        assertThat(merged).filteredOn(p -> !p.date().isBefore(TODAY.minusDays(719)))
                .hasSize(716).allMatch(p -> p.price().equals(new BigDecimal("100")));
        // weekly only before the first daily price
        assertThat(merged).filteredOn(p -> p.date().isBefore(TODAY.minusDays(719)))
                .isNotEmpty().allMatch(p -> p.price().equals(new BigDecimal("90")));
        assertThat(merged).isSortedAccordingTo(java.util.Comparator.comparing(Price::date));
        assertThat(merged.stream().map(Price::date).distinct().count()).isEqualTo(merged.size());
    }

    @Test
    void withoutAPriceOfTheSourceTheSeamIsToday() {
        List<Price> merged = HistoryMerge.merge(daily(TODAY.minusDays(5), TODAY, "100"), List.of(), null,
                new BigDecimal("100"), TODAY);

        assertThat(merged).extracting(Price::date).containsExactly(TODAY.minusDays(5), TODAY.minusDays(4),
                TODAY.minusDays(3), TODAY.minusDays(2), TODAY.minusDays(1));
    }

    @Test
    void anotherCoinWithTheSameSymbolGivesNothing() {
        List<Price> daily = daily(TODAY.minusDays(30), TODAY, "100");

        assertThat(HistoryMerge.merge(daily, List.of(), null, new BigDecimal("112"), TODAY)).isEmpty();
        assertThat(HistoryMerge.merge(daily, List.of(), null, new BigDecimal("89"), TODAY)).isEmpty();
        assertThat(HistoryMerge.merge(daily, List.of(), null, new BigDecimal("110"), TODAY)).isNotEmpty();
        assertThat(HistoryMerge.merge(daily, List.of(), null, null, TODAY)).isEmpty();
    }

    @Test
    void leavesOutPricesThatAreNotPositive() {
        List<Price> daily = List.of(price(TODAY.minusDays(2), "0"), price(TODAY.minusDays(1), "100"),
                price(TODAY, "100"));

        assertThat(HistoryMerge.merge(daily, List.of(), null, new BigDecimal("100"), TODAY))
                .extracting(Price::date).containsExactly(TODAY.minusDays(1));
    }

    @Test
    void nothingWithoutCandles() {
        assertThat(HistoryMerge.merge(List.of(), List.of(), null, new BigDecimal("100"), TODAY)).isEmpty();
    }
}
