package io.github.mirco104.budget.wealth;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.mirco104.budget.wealth.Allocation.Group;
import io.github.mirco104.budget.wealth.Allocation.Item;
import java.math.BigDecimal;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** R64: groups of the selection with shares over the selection only. */
class AllocationTest {

    private static Item item(String key, String group, String value) {
        return new Item(key, key, group, group, new BigDecimal(value));
    }

    private static final List<Item> ITEMS = List.of(
            item("A:1", "ETF", "6000"), item("A:2", "ETF", "2000"), item("A:3", "Krypto", "2000"),
            item("R:1", "Immobilie", "90000"));

    @Test
    void sharesAddUpOverTheSelection() {
        List<Group> groups = Allocation.of(ITEMS, Set.of("R:1"));

        assertThat(groups).extracting(Group::label).containsExactly("ETF", "Krypto", "Immobilie");
        assertThat(groups.get(0).value()).isEqualByComparingTo("8000.00");
        assertThat(groups.get(0).share()).isEqualByComparingTo("80.00");
        assertThat(groups.get(1).share()).isEqualByComparingTo("20.00");
        // An unselected group keeps its value but has no share
        assertThat(groups.get(2).selected()).isFalse();
        assertThat(groups.get(2).share()).isNull();
    }

    @Test
    void anUnselectedAssetLeavesItsGroupPartly() {
        List<Group> groups = Allocation.of(ITEMS, Set.of("R:1", "A:2"));

        assertThat(groups.get(0).value()).isEqualByComparingTo("6000.00");
        assertThat(groups.get(0).share()).isEqualByComparingTo("75.00");
        assertThat(groups.get(0).items().get(1).selected()).isFalse();
        assertThat(groups.get(0).items().get(0).share()).isEqualByComparingTo("75.00");
    }

    @Test
    void theLargestGroupFirst() {
        List<Group> groups = Allocation.of(ITEMS, Set.of());

        assertThat(groups).extracting(Group::label).containsExactly("Immobilie", "ETF", "Krypto");
    }

    @Test
    void anAccountWithoutMoneyKeepsItsAmountButHasNoShare() {
        List<Item> items = List.of(item("K:1", "Konten", "500"), item("K:2", "Konten", "0"),
                item("K:3", "Konten", "-120.5"), item("A:1", "ETF", "1500"));

        List<Group> groups = Allocation.of(items, Set.of());

        // R86: 500 of 2.000, the account below zero lowers neither its group nor the total
        assertThat(Allocation.total(items, Set.of())).isEqualByComparingTo("2000.00");
        assertThat(groups.get(1).value()).isEqualByComparingTo("500.00");
        assertThat(groups.get(1).share()).isEqualByComparingTo("25.00");
        assertThat(groups.get(1).items()).extracting(Allocation.Line::value)
                .containsExactly(new BigDecimal("500.00"), new BigDecimal("0.00"), new BigDecimal("-120.50"));
        assertThat(groups.get(1).items().get(2).share()).isNull();
    }

    @Test
    void aSelectedAccountBelowZeroIsNotIncluded() {
        List<Allocation.NotIncluded> left = Allocation.notIncluded(List.of(
                item("K:1", "K", "500"), item("K:2", "K", "0"), item("K:3", "K", "-120.5"), item("K:4", "K", "-80")),
                Set.of("K:4"));

        // Decision 133: an account with 0 changes no sum, an unselected one belongs to neither
        assertThat(left).containsExactly(new Allocation.NotIncluded("K:3", "K:3", new BigDecimal("-120.50")));
    }
}
