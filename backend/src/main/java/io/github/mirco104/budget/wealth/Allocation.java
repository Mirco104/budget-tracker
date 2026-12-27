package io.github.mirco104.budget.wealth;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * R64: the allocation of the selection into groups. Every item and every group can be unselected; shares are over the
 * selected items only. A group shows the value of its selected items, or of all when none is selected (then it has no
 * share). Selected groups first, the largest first; inside a group the same.
 */
public final class Allocation {

    public record Item(String key, String label, String groupKey, String groupLabel, BigDecimal value) {
    }

    public record Line(String key, String label, BigDecimal value, BigDecimal share, boolean selected) {
    }

    public record Group(String key, String label, BigDecimal value, BigDecimal share, boolean selected,
            List<Line> items) {
    }

    /** Decision 133: an account below zero, named under the chart. */
    public record NotIncluded(String key, String label, BigDecimal value) {
    }

    private Allocation() {
    }

    public static List<Group> of(List<Item> items, Set<String> excluded) {
        BigDecimal total = items.stream().filter(i -> !excluded.contains(i.key())).map(Item::value)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        Map<String, List<Item>> byGroup = new LinkedHashMap<>();
        items.forEach(i -> byGroup.computeIfAbsent(i.groupKey(), k -> new ArrayList<>()).add(i));
        List<Group> groups = new ArrayList<>();
        for (List<Item> members : byGroup.values()) {
            List<Line> lines = members.stream()
                    .map(i -> {
                        boolean selected = !excluded.contains(i.key());
                        return new Line(i.key(), i.label(), money(i.value()),
                                selected ? share(i.value(), total) : null, selected);
                    })
                    .sorted(ORDER_LINES)
                    .toList();
            boolean selected = lines.stream().anyMatch(Line::selected);
            BigDecimal value = lines.stream().filter(l -> !selected || l.selected()).map(Line::value)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            groups.add(new Group(members.get(0).groupKey(), members.get(0).groupLabel(), money(value),
                    selected ? share(value, total) : null, selected, lines));
        }
        groups.sort(Comparator.comparing(Group::selected).reversed().thenComparing(Group::value, Comparator.reverseOrder()));
        return groups;
    }

    /** Decision 133: the selected accounts below zero; they cannot be a slice. One with 0 changes no sum. */
    public static List<NotIncluded> notIncluded(List<Item> accounts, Set<String> excluded) {
        return accounts.stream()
                .filter(i -> i.value().signum() < 0 && !excluded.contains(i.key()))
                .map(i -> new NotIncluded(i.key(), i.label(), money(i.value())))
                .toList();
    }

    private static final Comparator<Line> ORDER_LINES =
            Comparator.comparing(Line::selected).reversed().thenComparing(Line::value, Comparator.reverseOrder());

    private static BigDecimal share(BigDecimal value, BigDecimal total) {
        return total.signum() == 0 ? null
                : value.multiply(BigDecimal.valueOf(100)).divide(total, 2, RoundingMode.HALF_UP);
    }

    private static BigDecimal money(BigDecimal value) {
        return value.setScale(2, RoundingMode.HALF_UP);
    }
}
