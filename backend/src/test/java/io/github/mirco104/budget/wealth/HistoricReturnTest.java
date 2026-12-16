package io.github.mirco104.budget.wealth;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.mirco104.budget.wealth.Valuation.Price;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

/** R66, F8: the suggested return per year from up to 10 years of prices, capped at 15 %, 5 % under 3 years. */
class HistoricReturnTest {

    private static final LocalDate TODAY = LocalDate.parse("2026-12-16");

    private static Price p(String date, String price) {
        return new Price(LocalDate.parse(date), new BigDecimal(price));
    }

    @Test
    void theAverageOverTenYears() {
        HistoricReturn r = HistoricReturn.suggest(List.of(p("2010-01-01", "50"), p("2016-12-16", "100"), p("2026-12-16", "200")), TODAY);

        // Only the last 10 years: 100 → 200 is 7,18 % per year
        assertThat(r.rate()).isEqualByComparingTo("7.18");
        assertThat(r.capped()).isFalse();
        assertThat(r.fallback()).isFalse();
    }

    @Test
    void above15PercentItIsCapped() {
        HistoricReturn r = HistoricReturn.suggest(List.of(p("2021-12-16", "100"), p("2026-12-16", "1080")), TODAY);

        assertThat(r.rate()).isEqualByComparingTo("15.00");
        assertThat(r.capped()).isTrue();
        assertThat(r.history()).isEqualByComparingTo("60.96");
    }

    @Test
    void underThreeYearsFivePercent() {
        HistoricReturn r = HistoricReturn.suggest(List.of(p("2025-01-01", "100"), p("2026-12-16", "300")), TODAY);

        assertThat(r.rate()).isEqualByComparingTo("5.00");
        assertThat(r.fallback()).isTrue();
        assertThat(HistoricReturn.suggest(List.of(), TODAY).rate()).isEqualByComparingTo("5.00");
    }
}
