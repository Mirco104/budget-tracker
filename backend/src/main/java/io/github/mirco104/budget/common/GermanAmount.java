package io.github.mirco104.budget.common;

import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.Locale;

/** An amount in a message to the user, for example "1.234,50 €". */
public final class GermanAmount {

    private GermanAmount() {
    }

    public static String format(BigDecimal amount) {
        return new DecimalFormat("#,##0.00", DecimalFormatSymbols.getInstance(Locale.GERMANY)).format(amount) + " €";
    }
}
