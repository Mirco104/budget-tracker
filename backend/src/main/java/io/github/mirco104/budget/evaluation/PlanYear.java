package io.github.mirco104.budget.evaluation;

import io.github.mirco104.budget.evaluation.PlanYearResponse.PlannedMonth;
import io.github.mirco104.budget.evaluation.PlanYearResponse.YearCategory;
import io.github.mirco104.budget.evaluation.PlanYearResponse.YearItem;
import io.github.mirco104.budget.plan.PlanCalculator;
import io.github.mirco104.budget.plan.RhythmUnit;
import io.github.mirco104.budget.plan.TermSchedule;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Rule R42 from docs/spezifikation.md, section 26: the plan per year per calculation category and the planned income
 * and expenses of the next 12 months. No Spring dependencies; rounded at the end (scale 2, HALF_UP).
 */
public final class PlanYear {

    static final int FORECAST_MONTHS = 12;
    private static final BigDecimal TWELVE = BigDecimal.valueOf(12);

    /**
     * A planned item version (P2 to P5): amount signed (R11), categoryId the calculation category (R32, null for
     * saving), unit null without a fixed date, schedule its terms (null without a fixed date).
     */
    public record Item(
            long id, String name, Long categoryId, String categoryName, String icon, BigDecimal amount,
            boolean saving, RhythmUnit unit, Integer count, YearMonth validFrom, YearMonth validTo,
            TermSchedule schedule) {

        PlanCalculator.ItemData data() {
            return new PlanCalculator.ItemData(id, categoryId, amount, saving, unit, count, validFrom, validTo);
        }
    }

    private PlanYear() {
    }

    /** R42 for the month (the current month H). */
    public static PlanYearResponse of(List<Item> items, YearMonth month) {
        PlanCalculator.Result plan = PlanCalculator.of(items.stream().map(Item::data).toList(), month);
        Map<Long, List<Item>> byCategory = new LinkedHashMap<>();
        for (Item item : items) {
            if (!item.saving() && item.amount().signum() < 0 && item.categoryId() != null
                    && PlanCalculator.validIn(item.data(), month)) {
                byCategory.computeIfAbsent(item.categoryId(), id -> new ArrayList<>()).add(item);
            }
        }
        List<YearCategory> categories = new ArrayList<>();
        BigDecimal[] total = {BigDecimal.ZERO};
        byCategory.forEach((id, list) -> {
            BigDecimal exact = BigDecimal.ZERO;
            List<YearItem> lines = new ArrayList<>();
            for (Item item : list) {
                BigDecimal share = PlanCalculator.exactShare(item.amount(), item.unit(), item.count());
                exact = exact.add(share);
                total[0] = total[0].add(share);
                lines.add(new YearItem(item.id(), item.name(), money(item.amount().abs()), item.unit(), item.count(),
                        money(share), money(share.multiply(TWELVE))));
            }
            lines.sort(Comparator.comparing(YearItem::yearly).reversed().thenComparing(YearItem::name));
            Item first = list.get(0);
            BigDecimal monthly = money(exact);
            categories.add(new YearCategory(id, first.categoryName(), first.icon(), monthly,
                    money(exact.multiply(TWELVE)), SpendingCalculator.share(monthly, plan.income()), lines));
        });
        categories.sort(Comparator.comparing(YearCategory::yearly).reversed().thenComparing(YearCategory::name));

        List<PlannedMonth> forecast = new ArrayList<>();
        for (int i = 0; i < FORECAST_MONTHS; i++) {
            YearMonth m = month.plusMonths(i);
            BigDecimal income = BigDecimal.ZERO;
            BigDecimal out = BigDecimal.ZERO;
            for (Item item : items) {
                if (!PlanCalculator.validIn(item.data(), m)) {
                    continue;
                }
                BigDecimal amount = item.schedule() == null ? item.amount().abs()
                        : item.amount().abs().multiply(BigDecimal.valueOf(
                                item.schedule().termsBetween(m.atDay(1), m.atEndOfMonth()).size()));
                if (!item.saving() && item.amount().signum() > 0) {
                    income = income.add(amount);
                } else {
                    out = out.add(amount);
                }
            }
            forecast.add(new PlannedMonth(m.toString(), money(income), money(out)));
        }
        int budgetCount = (int) items.stream()
                .filter(item -> PlanCalculator.validIn(item.data(), month)
                        && PlanCalculator.groupOf(item.data()) == PlanCalculator.Group.BUDGET)
                .count();
        return new PlanYearResponse(month.toString(), plan.income(), SpendingCalculator.share(plan.fixed(), plan.income()),
                SpendingCalculator.share(plan.budgets(), plan.income()), budgetCount, money(total[0]),
                money(total[0].multiply(TWELVE)), categories, forecast);
    }

    private static BigDecimal money(BigDecimal value) {
        return value.setScale(2, RoundingMode.HALF_UP);
    }
}
