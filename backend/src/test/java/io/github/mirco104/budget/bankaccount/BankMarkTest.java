package io.github.mirco104.budget.bankaccount;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;

/** R112: what a bank looks like before the user chooses it. */
class BankMarkTest {

    @Test
    void theInitialsOfTwoWordsOrTheStartOfOne() {
        assertThat(BankMark.shortName("Musterbank")).isEqualTo("MU");
        assertThat(BankMark.shortName("Beispiel Bank eG")).isEqualTo("BB");
        assertThat(BankMark.shortName("vr-bank Musterstadt")).isEqualTo("VB");
        assertThat(BankMark.shortName("  1. ökobank ")).isEqualTo("1Ö");
        assertThat(BankMark.shortName("X")).isEqualTo("X");
        // At most three characters, also when a letter gets longer in upper case, and never none
        assertThat(BankMark.shortName("ßß")).isEqualTo("SSS");
        assertThat(BankMark.shortName("***")).isEqualTo("?");
    }

    @Test
    void aNewBankGetsTheFirstFreeColor() {
        assertThat(BankMark.nextColor(List.of())).isZero();
        assertThat(BankMark.nextColor(List.of(0, 2))).isEqualTo(1);
        assertThat(BankMark.nextColor(List.of(0, 1, 2, 3, 4, 5))).isZero();
        assertThat(BankMark.nextColor(List.of(0, 1, 2, 3, 4, 5, 0))).isEqualTo(1);
    }
}
