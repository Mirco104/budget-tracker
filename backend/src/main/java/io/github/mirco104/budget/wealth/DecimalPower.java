package io.github.mirco104.budget.wealth;

import java.math.BigDecimal;
import java.math.MathContext;

/**
 * base^exponent for a fractional exponent in BigDecimal (34 digits), as exp(exponent × ln(base)). Used for returns per
 * year and monthly growth factors, so that no calculation needs double.
 */
public final class DecimalPower {

    private static final MathContext MC = MathContext.DECIMAL128;
    private static final BigDecimal TWO = BigDecimal.valueOf(2);
    private static final BigDecimal NEAR_ONE = new BigDecimal("0.001");
    private static final BigDecimal SMALL = new BigDecimal("0.01");
    private static final BigDecimal EPSILON = new BigDecimal("1e-36");

    private DecimalPower() {
    }

    public static BigDecimal pow(BigDecimal base, BigDecimal exponent) {
        if (base.signum() < 0) {
            throw new ArithmeticException("negative base");
        }
        if (exponent.signum() == 0) {
            return BigDecimal.ONE;
        }
        if (base.signum() == 0) {
            return BigDecimal.ZERO;
        }
        return exp(exponent.multiply(ln(base), MC));
    }

    /** ln(x) = 2^k × ln(x^(1/2^k)); near 1 by the series 2 × atanh((x − 1) ÷ (x + 1)). */
    static BigDecimal ln(BigDecimal x) {
        int halvings = 0;
        while (x.subtract(BigDecimal.ONE).abs().compareTo(NEAR_ONE) > 0) {
            x = x.sqrt(MC);
            halvings++;
        }
        BigDecimal z = x.subtract(BigDecimal.ONE).divide(x.add(BigDecimal.ONE), MC);
        BigDecimal z2 = z.multiply(z, MC);
        BigDecimal term = z;
        BigDecimal sum = BigDecimal.ZERO;
        for (int n = 1; term.abs().compareTo(EPSILON) > 0; n += 2) {
            sum = sum.add(term.divide(BigDecimal.valueOf(n), MC), MC);
            term = term.multiply(z2, MC);
        }
        return sum.multiply(TWO).multiply(TWO.pow(halvings), MC);
    }

    /** exp(y) = exp(y ÷ 2^k)^(2^k); for small y by the Taylor series. */
    static BigDecimal exp(BigDecimal y) {
        int halvings = 0;
        while (y.abs().compareTo(SMALL) > 0) {
            y = y.divide(TWO, MC);
            halvings++;
        }
        BigDecimal sum = BigDecimal.ONE;
        BigDecimal term = BigDecimal.ONE;
        for (int n = 1; term.abs().compareTo(EPSILON) > 0; n++) {
            term = term.multiply(y, MC).divide(BigDecimal.valueOf(n), MC);
            sum = sum.add(term, MC);
        }
        for (int i = 0; i < halvings; i++) {
            sum = sum.multiply(sum, MC);
        }
        return sum;
    }
}
