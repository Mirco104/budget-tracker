package io.github.mirco104.budget.wealth;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.mirco104.budget.wealth.PeriodReturn.Flow;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

/** R62: performance and return of a period (Modified Dietz), per year from one year on. */
class PeriodReturnTest {

    @Test
    void aDepositHalfWayCountsHalf() {
        PeriodReturn r = PeriodReturn.of(new BigDecimal("10000"), new BigDecimal("11000"),
                List.of(new Flow(LocalDate.parse("2026-07-02"), new BigDecimal("500"))),
                LocalDate.parse("2026-01-01"), LocalDate.parse("2027-01-01"));

        assertThat(r.performance()).isEqualByComparingTo("500.00");
        // 500 / (10000 + 500 x 183/365) = 500 / 10250.68
        assertThat(r.returnRate()).isEqualByComparingTo("4.88");
        assertThat(r.perYear()).isEqualByComparingTo("4.88");
    }

    @Test
    void aSaleAndPaidIncomeCountAsGain() {
        PeriodReturn r = PeriodReturn.of(new BigDecimal("1000"), new BigDecimal("600"),
                List.of(new Flow(LocalDate.parse("2026-01-01"), new BigDecimal("-500"))),
                LocalDate.parse("2026-01-01"), LocalDate.parse("2026-07-01"));

        assertThat(r.performance()).isEqualByComparingTo("100.00");
        assertThat(r.returnRate()).isEqualByComparingTo("20.00");
        // Under a year there is no rate per year
        assertThat(r.perYear()).isNull();
    }

    @Test
    void overThreeYearsTheRatePerYear() {
        PeriodReturn r = PeriodReturn.of(new BigDecimal("1000"), new BigDecimal("1331"), List.of(),
                LocalDate.parse("2024-01-01"), LocalDate.parse("2027-01-01"));

        assertThat(r.returnRate()).isEqualByComparingTo("33.10");
        assertThat(r.perYear()).isEqualByComparingTo("10.00");
    }

    @Test
    void withoutCapitalThereIsNoRate() {
        PeriodReturn r = PeriodReturn.of(BigDecimal.ZERO, BigDecimal.ZERO, List.of(),
                LocalDate.parse("2026-01-01"), LocalDate.parse("2026-12-31"));

        assertThat(r.returnRate()).isNull();
    }

    /** Also when later deposits lift the capital above zero: a percent of a debt says nothing. */
    @Test
    void aNegativeStartHasNoRateButItsPerformance() {
        PeriodReturn r = PeriodReturn.of(new BigDecimal("-10575"), new BigDecimal("5000"),
                List.of(new Flow(LocalDate.parse("2026-01-02"), new BigDecimal("15345"))),
                LocalDate.parse("2026-01-01"), LocalDate.parse("2027-01-01"));

        assertThat(r.performance()).isEqualByComparingTo("230.00");
        assertThat(r.returnRate()).isNull();
        assertThat(r.perYear()).isNull();
    }
}
