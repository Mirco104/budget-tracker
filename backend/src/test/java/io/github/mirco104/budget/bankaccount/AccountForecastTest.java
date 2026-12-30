package io.github.mirco104.budget.bankaccount;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.mirco104.budget.bankaccount.AccountForecast.Budget;
import io.github.mirco104.budget.bankaccount.AccountForecast.Flow;
import io.github.mirco104.budget.bankaccount.AccountForecast.Goal;
import io.github.mirco104.budget.bankaccount.AccountForecast.Result;
import io.github.mirco104.budget.bankaccount.AccountForecast.Shortage;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** R100 to R103 (section 31). */
class AccountForecastTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 10);

    @Test
    void theEndOfTheMonthIsTheBalanceWithTheOpenTermsAndWithoutTheOpenBudgets() {
        Result result = AccountForecast.of(money("3120"),
                List.of(flow(28, "2600"), flow(15, "-620"), flow(15, "-64"), flow(15, "-150"), flow(15, "-250"), flow(20, "-15")),
                money("345"), money("36.72"), List.of());

        assertThat(result.incoming()).isEqualTo(money("2600.00"));
        assertThat(result.outgoing()).isEqualTo(money("1099.00"));
        assertThat(result.monthEnd()).isEqualTo(money("4276.00"));
        assertThat(result.free()).isEqualTo(money("4239.28"));
    }

    @Test
    void theGoalsTakeTheirPartAndTheRestIsFree() {
        Result result = AccountForecast.of(money("10000"), List.of(flow(15, "150")), money("0"), money("400"),
                List.of(new Goal(1, money("2150")), new Goal(2, money("900"))));

        assertThat(result.monthEnd()).isEqualTo(money("10150.00"));
        assertThat(result.goals()).isEqualTo(Map.of(1L, money("2150.00"), 2L, money("900.00")));
        assertThat(result.free()).isEqualTo(money("6700.00"));
        assertThat(result.rest()).isEqualTo(money("6700.00"));
    }

    @Test
    void whatIsMissingLeavesTheLastGoalFirstThenTheOneBefore() {
        List<Goal> goals = List.of(new Goal(7, money("900")), new Goal(3, money("2000")));

        Result one = AccountForecast.of(money("2700"), List.of(), money("0"), money("400"), goals);
        assertThat(one.goals()).isEqualTo(Map.of(3L, money("2000.00"), 7L, money("300.00")));
        assertThat(one.free()).isEqualTo(money("0.00"));
        assertThat(one.rest()).isEqualTo(money("-600.00"));

        Result both = AccountForecast.of(money("1900"), List.of(), money("0"), money("400"), goals);
        assertThat(both.goals()).isEqualTo(Map.of(3L, money("1500.00"), 7L, money("0.00")));
        assertThat(both.free()).isEqualTo(money("0.00"));
    }

    @Test
    void belowTheReservesTheGoalsAreEmptyAndTheRestIsMissing() {
        Result result = AccountForecast.of(money("300"), List.of(), money("0"), money("400"), List.of(new Goal(1, money("50"))));

        assertThat(result.goals()).isEqualTo(Map.of(1L, money("0.00")));
        assertThat(result.free()).isEqualTo(money("-100.00"));
    }

    @Test
    void tickingOffChangesNothingAtTheEndOfTheMonth() {
        // Open: the rate still comes in and counts for the goal; booked: both are in the balance and the stand
        Result open = AccountForecast.of(money("1000"), List.of(flow(15, "150")), money("0"), money("0"),
                List.of(new Goal(1, AccountForecast.goalAtMonthEnd(money("200"), List.of(money("150"))))));
        Result booked = AccountForecast.of(money("1150"), List.of(), money("0"), money("0"),
                List.of(new Goal(1, AccountForecast.goalAtMonthEnd(money("350"), List.of()))));

        assertThat(booked.monthEnd()).isEqualTo(open.monthEnd());
        assertThat(booked.goals()).isEqualTo(open.goals());
        assertThat(booked.free()).isEqualTo(open.free());
    }

    @Test
    void aReserveCountsWithoutWhatItStillPaysThisMonth() {
        assertThat(AccountForecast.reserveAtMonthEnd(money("480"), List.of(money("480")))).isEqualTo(money("0.00"));
        assertThat(AccountForecast.reserveAtMonthEnd(money("400"), List.of(money("480")))).isEqualTo(money("0.00"));
        assertThat(AccountForecast.reserveAtMonthEnd(money("400"), List.of())).isEqualTo(money("400.00"));
    }

    @Test
    void anOpenBudgetIsThePlanWithoutWhatIsSpentAtLeastZero() {
        List<Budget> budgets = List.of(new Budget(1, 10, money("400")), new Budget(1, 11, money("150")), new Budget(1, 12, money("80")));

        Map<Budget, BigDecimal> open = AccountForecast.openBudgets(budgets,
                Map.of(10L, money("190"), 11L, money("170"), 12L, money("-5")));

        assertThat(budgets.stream().map(open::get)).containsExactly(money("210.00"), money("0.00"), money("80.00"));
    }

    @Test
    void aCategoryWithBudgetsOnTwoAccountsIsSpentOnTheFirstOneFirst() {
        List<Budget> budgets = List.of(new Budget(1, 10, money("100")), new Budget(2, 10, money("50")));

        Map<Budget, BigDecimal> open = AccountForecast.openBudgets(budgets, Map.of(10L, money("120")));

        assertThat(budgets.stream().map(open::get)).containsExactly(money("0.00"), money("30.00"));
    }

    @Test
    void theShortageNamesItsFirstDayAndTheLowestBalance() {
        Shortage shortage = AccountForecast.shortage(money("700"),
                List.of(flow(28, "2600"), flow(15, "-1084"), flow(20, "-15")), money("0"), TODAY);

        assertThat(shortage).isEqualTo(new Shortage(LocalDate.of(2026, 12, 15), money("-399.00")));
    }

    @Test
    void onlyTheFirstShortageCounts() {
        Shortage shortage = AccountForecast.shortage(money("100"),
                List.of(flow(12, "-150"), flow(15, "500"), flow(20, "-2000")), money("0"), TODAY);

        assertThat(shortage).isEqualTo(new Shortage(LocalDate.of(2026, 12, 12), money("-50.00")));
    }

    @Test
    void theSumOfADayAndTheOwnLowerLimitCount() {
        List<Flow> sameDay = List.of(flow(15, "-900"), flow(15, "850"));
        assertThat(AccountForecast.shortage(money("100"), sameDay, money("0"), TODAY)).isNull();
        assertThat(AccountForecast.shortage(money("100"), sameDay, money("100"), TODAY))
                .isEqualTo(new Shortage(LocalDate.of(2026, 12, 15), money("50.00")));
        // On the limit is not below it
        assertThat(AccountForecast.shortage(money("150"), sameDay, money("100"), TODAY)).isNull();
    }

    @Test
    void whatIsOverdueCountsToday() {
        assertThat(AccountForecast.shortage(money("100"), List.of(flow(1, "-150")), money("0"), TODAY))
                .isEqualTo(new Shortage(TODAY, money("-50.00")));
        assertThat(AccountForecast.shortage(money("-20"), List.of(), money("0"), TODAY))
                .isEqualTo(new Shortage(TODAY, money("-20.00")));
        assertThat(AccountForecast.shortage(money("-20"), List.of(flow(1, "50")), money("0"), TODAY)).isNull();
    }

    private static Flow flow(int day, String amount) {
        return new Flow(LocalDate.of(2026, 12, day), money(amount));
    }

    private static BigDecimal money(String amount) {
        return new BigDecimal(amount);
    }
}
