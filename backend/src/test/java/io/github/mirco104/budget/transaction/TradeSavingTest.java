package io.github.mirco104.budget.transaction;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.mirco104.budget.transaction.SavingFlow.Side;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

/** R58, R59 (section 28): a buy is a transfer into the asset, a sale out of it; income set aside is no income. */
class TradeSavingTest {

    private static final BigDecimal CASH = new BigDecimal("400.00");

    @Test
    void aBuyFromTheEverydayAccountIsSaving() {
        assertThat(SavingFlow.tradeSaving(true, Side.AVAILABLE, CASH)).isEqualByComparingTo("400.00");
    }

    @Test
    void aBuyFromTheDepotCashIsNeutral() {
        assertThat(SavingFlow.tradeSaving(true, Side.SET_ASIDE, CASH)).isEqualByComparingTo("0");
    }

    @Test
    void aSaleOntoTheEverydayAccountIsWithdrawal() {
        assertThat(SavingFlow.tradeSaving(false, Side.AVAILABLE, CASH)).isEqualByComparingTo("-400.00");
        assertThat(SavingFlow.tradeSaving(false, Side.SET_ASIDE, CASH)).isEqualByComparingTo("0");
    }

    @Test
    void moneyOutsideTheAppIsNeutral() {
        assertThat(SavingFlow.tradeSaving(true, Side.OUTSIDE, CASH)).isEqualByComparingTo("0");
        assertThat(SavingFlow.tradeSaving(false, Side.OUTSIDE, CASH)).isEqualByComparingTo("0");
    }

    @Test
    void incomeCountsOnlyOnAnEverydayAccount() {
        assertThat(SavingFlow.incomeCounts(Side.AVAILABLE)).isTrue();
        assertThat(SavingFlow.incomeCounts(Side.SET_ASIDE)).isFalse();
    }
}
