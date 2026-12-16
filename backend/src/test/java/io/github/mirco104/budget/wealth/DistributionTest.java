package io.github.mirco104.budget.wealth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.mirco104.budget.wealth.Distribution.Part;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Section 28.4: plan a one-time investment in euro and percent. */
class DistributionTest {

    private static BigDecimal b(String value) {
        return new BigDecimal(value);
    }

    @Test
    void thirdsAddUpToTheAmount() {
        Distribution d = Distribution.of(b("1000"), List.of(new Part(1, null, b("33.33")), new Part(2, null, b("33.33")),
                new Part(3, null, b("33.33"))));

        assertThat(d.amounts()).extracting(BigDecimal::toPlainString).containsExactly("333.33", "333.33", "333.34");
        assertThat(d.open()).isEqualByComparingTo("0.00");
    }

    @Test
    void euroFirstThenPercentOfTheRest() {
        Distribution d = Distribution.of(b("1000"), List.of(new Part(1, b("400"), null), new Part(2, null, b("50"))));

        assertThat(d.amounts()).extracting(BigDecimal::toPlainString).containsExactly("400.00", "300.00");
        assertThat(d.open()).isEqualByComparingTo("300.00");
    }

    @Test
    void tooMuchIsAnError() {
        assertThatThrownBy(() -> Distribution.of(b("1000"), List.of(new Part(1, b("1200"), null))))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Distribution.of(b("1000"), List.of(new Part(1, null, b("60")), new Part(2, null, b("50")))))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
