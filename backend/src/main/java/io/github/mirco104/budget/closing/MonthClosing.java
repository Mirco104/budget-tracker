package io.github.mirco104.budget.closing;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** Rule P10 from docs/spezifikation.md, section 19: what is left of a month. No Spring dependencies. */
public final class MonthClosing {

    private MonthClosing() {
    }

    /**
     * P10, R92: Übrig = income − expenses − Gespart − set aside for reserves + paid from what was set aside (actuals, P1,
     * expenses without sign).
     */
    public static BigDecimal leftover(BigDecimal income, BigDecimal expenses, BigDecimal saving, BigDecimal setAside,
            BigDecimal paidFromSetAside) {
        return income.subtract(expenses).subtract(saving).subtract(setAside).add(paidFromSetAside)
                .setScale(2, RoundingMode.HALF_UP);
    }
}
