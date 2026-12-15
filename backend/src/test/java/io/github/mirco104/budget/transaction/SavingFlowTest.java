package io.github.mirco104.budget.transaction;

import static io.github.mirco104.budget.transaction.SavingFlow.Side.AVAILABLE;
import static io.github.mirco104.budget.transaction.SavingFlow.Side.OUTSIDE;
import static io.github.mirco104.budget.transaction.SavingFlow.Side.SET_ASIDE;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.mirco104.budget.bankaccount.AccountRole;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class SavingFlowTest {

    @Test
    void anEverydayAccountIsAvailableAndEverythingElseSetAside() {
        assertThat(SavingFlow.side(AccountRole.EVERYDAY, false)).isEqualTo(AVAILABLE);
        assertThat(SavingFlow.side(AccountRole.SAVINGS, false)).isEqualTo(SET_ASIDE);
        assertThat(SavingFlow.side(AccountRole.DEPOT, false)).isEqualTo(SET_ASIDE);
        assertThat(SavingFlow.side(null, false)).isEqualTo(OUTSIDE);
    }

    // E40: a row of the import whose other side is unknown; money onto available money is Entsparen
    @Test
    void theDirectionOfASingleRowFollowsItsOwnAccount() {
        assertThat(SavingFlow.withdrawalOfRow(false, AVAILABLE)).isFalse();
        assertThat(SavingFlow.withdrawalOfRow(true, AVAILABLE)).isTrue();
        assertThat(SavingFlow.withdrawalOfRow(false, SET_ASIDE)).isTrue();
        assertThat(SavingFlow.withdrawalOfRow(true, SET_ASIDE)).isFalse();
    }

    @Test
    void aPotIsSetAsideOnEveryAccount() {
        assertThat(SavingFlow.side(AccountRole.EVERYDAY, true)).isEqualTo(SET_ASIDE);
        assertThat(SavingFlow.side(AccountRole.SAVINGS, true)).isEqualTo(SET_ASIDE);
    }

    @Test
    void theTickIsPreselectedBetweenAvailableAndSetAsideOnly() {
        assertThat(SavingFlow.preselected(AVAILABLE, SET_ASIDE)).isTrue();
        assertThat(SavingFlow.preselected(SET_ASIDE, AVAILABLE)).isTrue();
        assertThat(SavingFlow.preselected(AVAILABLE, AVAILABLE)).isFalse();
        assertThat(SavingFlow.preselected(SET_ASIDE, SET_ASIDE)).isFalse();
        // decision of 13.12.2026: from outside the app it is neutral by default
        assertThat(SavingFlow.preselected(OUTSIDE, SET_ASIDE)).isFalse();
        assertThat(SavingFlow.preselected(OUTSIDE, AVAILABLE)).isFalse();
    }

    @Test
    void savingIsPositiveIntoSetAsideMoneyAndNegativeOutOfIt() {
        assertThat(SavingFlow.amount(new BigDecimal("-200.00"), SET_ASIDE)).isEqualByComparingTo("200.00");
        assertThat(SavingFlow.amount(new BigDecimal("200.00"), SET_ASIDE)).isEqualByComparingTo("200.00");
        assertThat(SavingFlow.amount(new BigDecimal("-600.00"), AVAILABLE)).isEqualByComparingTo("-600.00");
        assertThat(SavingFlow.amount(new BigDecimal("600.00"), AVAILABLE)).isEqualByComparingTo("-600.00");
    }

    @Test
    void anUnknownTargetIsTheOtherKindOfMoney() {
        assertThat(SavingFlow.unknownTarget(AVAILABLE)).isEqualTo(SET_ASIDE);
        assertThat(SavingFlow.unknownTarget(SET_ASIDE)).isEqualTo(AVAILABLE);
        assertThat(SavingFlow.unknownTarget(OUTSIDE)).isEqualTo(AVAILABLE);
    }

    // E31: the preselected direction
    @org.junit.jupiter.api.Test
    void theDirectionIsEntsparenOnlyIntoAvailableMoneyFromElsewhere() {
        org.assertj.core.api.Assertions.assertThat(SavingFlow.withdrawal(SavingFlow.Side.SET_ASIDE, SavingFlow.Side.AVAILABLE)).isTrue();
        org.assertj.core.api.Assertions.assertThat(SavingFlow.withdrawal(SavingFlow.Side.OUTSIDE, SavingFlow.Side.AVAILABLE)).isTrue();
        org.assertj.core.api.Assertions.assertThat(SavingFlow.withdrawal(SavingFlow.Side.AVAILABLE, SavingFlow.Side.OUTSIDE)).isFalse();
        org.assertj.core.api.Assertions.assertThat(SavingFlow.withdrawal(SavingFlow.Side.AVAILABLE, SavingFlow.Side.AVAILABLE)).isFalse();
        org.assertj.core.api.Assertions.assertThat(SavingFlow.withdrawal(SavingFlow.Side.AVAILABLE, SavingFlow.Side.SET_ASIDE)).isFalse();
    }
}
