package io.github.mirco104.budget.wealth;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.mirco104.budget.wealth.SavingRateFlow.Flow;
import io.github.mirco104.budget.wealth.SavingRateFlow.Item;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** R65, R69: the Sparrate of the plan flows into savings plans, Spartöpfe (R51) and what is still free. */
class SavingRateFlowTest {

    private static final UUID PLAN = UUID.randomUUID();
    private static final UUID GOAL_ITEM = UUID.randomUUID();
    private static final UUID FREE_ITEM = UUID.randomUUID();
    private static final UUID PLAN_WITH_GOAL = UUID.randomUUID();

    private static BigDecimal b(String value) {
        return new BigDecimal(value);
    }

    @Test
    void theRateIsEverySavingItemPlusTheReserveRates() {
        List<Item> items = List.of(
                new Item(PLAN, b("400"), true, null),
                new Item(GOAL_ITEM, b("60"), false, 7L),
                new Item(FREE_ITEM, b("80"), false, null),
                // A savings plan that also belongs to a goal counts once, as a savings plan
                new Item(PLAN_WITH_GOAL, b("50"), true, 7L));

        Flow flow = SavingRateFlow.of(items, List.of(b("36"), b("24")));

        assertThat(flow.rate()).isEqualByComparingTo("650.00");
        assertThat(flow.plans()).isEqualByComparingTo("450.00");
        assertThat(flow.pots()).isEqualByComparingTo("120.00");
        // Reserves, the goal and the rate without either
        assertThat(flow.aside()).isEqualByComparingTo("200.00");
    }

    @Test
    void aGoalGetsTheMonthlySharesOfItsItemsThatAreNoSavingsPlan() {
        List<Item> items = List.of(
                new Item(GOAL_ITEM, b("60"), false, 7L),
                new Item(UUID.randomUUID(), b("15.50"), false, 7L),
                new Item(PLAN_WITH_GOAL, b("50"), true, 7L),
                new Item(FREE_ITEM, b("80"), false, null));

        Map<Long, BigDecimal> byGoal = SavingRateFlow.goalMonthly(items);

        assertThat(byGoal).containsOnlyKeys(7L);
        assertThat(byGoal.get(7L)).isEqualByComparingTo("75.50");
    }

    @Test
    void theSplitOfARateIsScaledToTheMonthAndTheRoundingRestStaysOpen() {
        // A quarterly rate of 300 is 100 a month; 100 + 100 + 100 of the rate become 33.33 each, 0.01 stays open
        List<BigDecimal> parts = SavingRateFlow.monthlyParts(b("300"), b("100"), List.of(b("100"), b("100"), b("100")));

        assertThat(parts).containsExactly(b("33.33"), b("33.33"), b("33.33"));
        assertThat(SavingRateFlow.open(b("100"), parts)).isEqualByComparingTo("0.01");
        // A monthly rate keeps its amounts; without a split everything is open
        assertThat(SavingRateFlow.monthlyParts(b("250"), b("250"), List.of(b("150"), b("50"))))
                .containsExactly(b("150.00"), b("50.00"));
        assertThat(SavingRateFlow.open(b("250"), List.of())).isEqualByComparingTo("250.00");
    }

    @Test
    void nothingPlannedIsAllZero() {
        Flow flow = SavingRateFlow.of(List.of(), List.of());

        assertThat(flow.rate()).isEqualByComparingTo("0.00");
        assertThat(flow.aside()).isEqualByComparingTo("0.00");
    }
}
