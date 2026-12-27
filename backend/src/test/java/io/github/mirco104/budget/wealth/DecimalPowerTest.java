package io.github.mirco104.budget.wealth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.math.MathContext;
import org.junit.jupiter.api.Test;

/** A power with a fractional exponent in BigDecimal, so that no calculation needs double (CLAUDE.md: money). */
class DecimalPowerTest {

    private static BigDecimal b(String value) {
        return new BigDecimal(value);
    }

    private static BigDecimal round(BigDecimal value) {
        return value.round(new MathContext(15));
    }

    @Test
    void monthlyFactorOfFivePercent() {
        assertThat(round(DecimalPower.pow(b("1.05"), BigDecimal.ONE.divide(b("12"), MathContext.DECIMAL128))))
                .isEqualByComparingTo("1.00407412378365");
    }

    @Test
    void squareRootAndWholeExponents() {
        assertThat(round(DecimalPower.pow(b("2"), b("0.5")))).isEqualByComparingTo("1.41421356237310");
        assertThat(round(DecimalPower.pow(b("1.1"), b("3")))).isEqualByComparingTo("1.331");
        assertThat(round(DecimalPower.pow(b("4"), b("-0.5")))).isEqualByComparingTo("0.5");
    }

    @Test
    void edgeCases() {
        assertThat(DecimalPower.pow(b("1.23"), BigDecimal.ZERO)).isEqualByComparingTo("1");
        assertThat(DecimalPower.pow(BigDecimal.ONE, b("7.5"))).isEqualByComparingTo("1");
        assertThat(DecimalPower.pow(BigDecimal.ZERO, b("2.5"))).isEqualByComparingTo("0");
        assertThat(round(DecimalPower.pow(b("0.5"), b("0.25")))).isEqualByComparingTo("0.840896415253715");
        assertThat(round(DecimalPower.pow(b("250"), b("0.1")))).isEqualByComparingTo("1.73697673221969");
    }

    @Test
    void negativeBaseIsAnError() {
        assertThatThrownBy(() -> DecimalPower.pow(b("-1"), b("0.5"))).isInstanceOf(ArithmeticException.class);
    }
}
