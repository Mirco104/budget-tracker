package io.github.mirco104.budget.wealth;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.mirco104.budget.wealth.SavingRateFlow.Flow;
import io.github.mirco104.budget.wealth.SavingRateFlow.Item;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** R81, R106: the Sparraten of the plan go into savings plans or to accounts; the reserves stand beside them. */
class SavingRateFlowTest {

    private static BigDecimal b(String value) {
        return new BigDecimal(value);
    }

    @Test
    void theRateIsEverySavingItemWithoutTheReserves() {
        List<Item> items = List.of(
                new Item(UUID.randomUUID(), b("400"), true),
                new Item(UUID.randomUUID(), b("60"), false),
                new Item(UUID.randomUUID(), b("80"), false),
                new Item(UUID.randomUUID(), b("50"), true));

        Flow flow = SavingRateFlow.of(items, List.of(b("36"), b("24")));

        assertThat(flow.rate()).isEqualByComparingTo("590.00");
        assertThat(flow.plans()).isEqualByComparingTo("450.00");
        assertThat(flow.accounts()).isEqualByComparingTo("140.00");
        assertThat(flow.reserves()).isEqualByComparingTo("60.00");
    }

    @Test
    void theMonthlyPartsAddUpToTheMonthlyShare() {
        // A quarterly rate of 300 is 100 a month; the cent goes to the largest part, the first of equal ones
        assertThat(SavingRateFlow.monthlyParts(b("300"), b("100"), List.of(b("100"), b("100"), b("100"))))
                .containsExactly(b("33.34"), b("33.33"), b("33.33"));
        // 25 a week are 108.33 a month
        List<BigDecimal> week = SavingRateFlow.monthlyParts(b("25"), b("108.3333"), List.of(b("12.33"), b("12.67")));
        assertThat(week).containsExactly(b("53.42"), b("54.91"));
        assertThat(SavingRateFlow.open(b("108.3333"), week)).isEqualByComparingTo("0");
        // A monthly rate keeps its amounts
        assertThat(SavingRateFlow.monthlyParts(b("250"), b("250"), List.of(b("150"), b("50"))))
                .containsExactly(b("150.00"), b("50.00"));
    }

    @Test
    void onlyWhatHasNoAssetStaysOpen() {
        assertThat(SavingRateFlow.open(b("250"), List.of())).isEqualByComparingTo("250.00");
        List<BigDecimal> parts = SavingRateFlow.monthlyParts(b("25"), b("108.3333"), List.of(b("10"), b("5")));
        assertThat(parts).containsExactly(b("43.34"), b("21.66"));
        assertThat(SavingRateFlow.open(b("108.3333"), parts)).isEqualByComparingTo("43.33");
        assertThat(SavingRateFlow.monthlyParts(b("25"), b("108.3333"), List.of())).isEmpty();
    }

    @Test
    void aRateBelowItsSplitCutsThePartsInProportion() {
        assertThat(SavingRateFlow.monthlyParts(b("30"), b("30"), List.of(b("40"), b("20"))))
                .containsExactly(b("20.00"), b("10.00"));
    }

    @Test
    void nothingPlannedIsAllZero() {
        Flow flow = SavingRateFlow.of(List.of(), List.of());

        assertThat(flow.rate()).isEqualByComparingTo("0.00");
        assertThat(flow.accounts()).isEqualByComparingTo("0.00");
    }
}
