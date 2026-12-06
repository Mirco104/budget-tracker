package io.github.mirco104.budget.evaluation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import io.github.mirco104.budget.evaluation.PlanYear.Item;
import io.github.mirco104.budget.evaluation.PlanYearResponse.PlannedMonth;
import io.github.mirco104.budget.evaluation.PlanYearResponse.YearCategory;
import io.github.mirco104.budget.evaluation.PlanYearResponse.YearItem;
import io.github.mirco104.budget.plan.RhythmUnit;
import io.github.mirco104.budget.plan.TermSchedule;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Rule R42 from docs/spezifikation.md, section 26: the plan per year and the next 12 months. */
class PlanYearTest {

    private static final YearMonth DECEMBER = YearMonth.of(2026, 12);
    private static final YearMonth VALID_FROM = YearMonth.of(2026, 1);

    private static long ids = 0;

    private static Item item(
            String name, Long categoryId, String category, String amount, boolean saving, RhythmUnit unit,
            Integer count, String anchor, YearMonth from, YearMonth to) {
        TermSchedule schedule = unit == null ? null : new TermSchedule(unit, count, LocalDate.parse(anchor), from, to);
        return new Item(++ids, name, categoryId, category, null, new BigDecimal(amount), saving, unit, count, from, to,
                schedule);
    }

    private static Item monthly(String name, Long categoryId, String category, String amount, String anchor) {
        return item(name, categoryId, category, amount, false, RhythmUnit.MONTH, 1, anchor, VALID_FROM, null);
    }

    private static final List<Item> ITEMS = List.of(
            monthly("Gehalt", 9L, "Gehalt", "3000.00", "2026-01-28"),
            monthly("Strom", 1L, "Wohnen", "-60.00", "2026-01-15"),
            monthly("Miete", 1L, "Wohnen", "-800.00", "2026-01-01"),
            item("Lebensmittel", 2L, "Lebensmittel", "-400.00", false, null, null, null, VALID_FROM, null),
            item("Versicherung", 3L, "Versicherung", "-120.00", false, RhythmUnit.MONTH, 12, "2027-03-01", VALID_FROM,
                    null),
            item("Sparplan", null, null, "200.00", true, RhythmUnit.MONTH, 1, "2026-01-02", VALID_FROM, null),
            // Ended before December: not in the plan of H
            item("Altes Abo", 2L, "Lebensmittel", "-30.00", false, RhythmUnit.MONTH, 1, "2026-01-05", VALID_FROM,
                    YearMonth.of(2026, 11)),
            // Starts in February: only in the forecast from then on
            item("Kita", 4L, "Kinder", "-150.00", false, null, null, null, YearMonth.of(2027, 2), null));

    @Test
    void categoriesWithMonthYearAndShareOfIncome() {
        PlanYearResponse result = PlanYear.of(ITEMS, DECEMBER);

        assertThat(result.month()).isEqualTo("2026-12");
        assertThat(result.income()).isEqualByComparingTo("3000.00");
        // Fixed 800 + 60 + 10 = 870 of 3000; budgets 400 of 3000 in one budget
        assertThat(result.fixedShare()).isEqualByComparingTo("29.0");
        assertThat(result.budgetShare()).isEqualByComparingTo("13.3");
        assertThat(result.budgetCount()).isEqualTo(1);
        assertThat(result.monthly()).isEqualByComparingTo("1270.00");
        assertThat(result.yearly()).isEqualByComparingTo("15240.00");
        assertThat(result.categories())
                .extracting(YearCategory::name, YearCategory::monthly, YearCategory::yearly, YearCategory::share)
                .containsExactly(
                        tuple("Wohnen", new BigDecimal("860.00"), new BigDecimal("10320.00"), new BigDecimal("28.7")),
                        tuple("Lebensmittel", new BigDecimal("400.00"), new BigDecimal("4800.00"),
                                new BigDecimal("13.3")),
                        tuple("Versicherung", new BigDecimal("10.00"), new BigDecimal("120.00"), new BigDecimal("0.3")));
    }

    @Test
    void itemsOfACategoryByTheirMonthlyShare() {
        PlanYearResponse result = PlanYear.of(ITEMS, DECEMBER);

        assertThat(result.categories().get(0).items())
                .extracting(YearItem::name, YearItem::amount, YearItem::monthly, YearItem::yearly)
                .containsExactly(
                        tuple("Miete", new BigDecimal("800.00"), new BigDecimal("800.00"), new BigDecimal("9600.00")),
                        tuple("Strom", new BigDecimal("60.00"), new BigDecimal("60.00"), new BigDecimal("720.00")));
        assertThat(result.categories().get(2).items().get(0).rhythmCount()).isEqualTo(12);
    }

    @Test
    void theYearUsesTheUnroundedMonthlyShare() {
        Item weekly = item("Bäcker", 2L, "Lebensmittel", "-10.00", false, RhythmUnit.WEEK, 1, "2026-01-05",
                VALID_FROM, null);

        PlanYearResponse result = PlanYear.of(List.of(weekly), DECEMBER);

        // 10 × 52 / 12 = 43.333…; the year is 520, not 43.33 × 12 = 519.96
        assertThat(result.categories().get(0).monthly()).isEqualByComparingTo("43.33");
        assertThat(result.categories().get(0).yearly()).isEqualByComparingTo("520.00");
        // Without planned income there is no share
        assertThat(result.categories().get(0).share()).isNull();
    }

    @Test
    void nextTwelveMonthsWithTheTermsOfEachMonth() {
        PlanYearResponse result = PlanYear.of(ITEMS, DECEMBER);

        assertThat(result.forecast()).hasSize(12);
        assertThat(result.forecast())
                .extracting(PlannedMonth::month, PlannedMonth::plannedIncome, PlannedMonth::plannedOut)
                .startsWith(
                        // 800 + 60 + 400 budget + 200 saving
                        tuple("2026-12", new BigDecimal("3000.00"), new BigDecimal("1460.00")),
                        tuple("2027-01", new BigDecimal("3000.00"), new BigDecimal("1460.00")),
                        // Kita from February
                        tuple("2027-02", new BigDecimal("3000.00"), new BigDecimal("1610.00")),
                        // The insurance is due in March
                        tuple("2027-03", new BigDecimal("3000.00"), new BigDecimal("1730.00")));
        assertThat(result.forecast().get(11).month()).isEqualTo("2027-11");
    }

    @Test
    void withoutItemsEverythingIsEmpty() {
        PlanYearResponse result = PlanYear.of(List.of(), DECEMBER);

        assertThat(result.income()).isEqualByComparingTo("0.00");
        assertThat(result.categories()).isEmpty();
        assertThat(result.forecast()).extracting(PlannedMonth::plannedOut).containsOnly(new BigDecimal("0.00"));
    }
}
