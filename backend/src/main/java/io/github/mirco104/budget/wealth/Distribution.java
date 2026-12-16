package io.github.mirco104.budget.wealth;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;

/**
 * Section 28.4, "Einmalanlage planen": an amount onto assets, each part in euro or in percent. Euro parts come first,
 * percent parts take their share of the rest. Percents that add up to 100 within their rounding (0,01 each, as 3 ×
 * 33,33 %) share the whole rest by their ratio, and the last one takes what rounding left.
 * More than the amount, or more than 100 %, is an error. A plan only; nothing is booked.
 */
public record Distribution(List<BigDecimal> amounts, BigDecimal open) {

    public record Part(long assetId, BigDecimal euro, BigDecimal percent) {
    }

    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    public static Distribution of(BigDecimal total, List<Part> parts) {
        BigDecimal euros = parts.stream().filter(p -> p.euro() != null).map(Part::euro)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal percents = parts.stream().filter(p -> p.euro() == null && p.percent() != null).map(Part::percent)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        if (euros.compareTo(total) > 0 || percents.compareTo(HUNDRED) > 0) {
            throw new IllegalArgumentException("more than the amount");
        }
        BigDecimal rest = total.subtract(euros);
        long count = parts.stream().filter(p -> p.euro() == null && p.percent() != null).count();
        boolean whole = count > 0 && percents.compareTo(HUNDRED.subtract(new BigDecimal("0.01").multiply(BigDecimal.valueOf(count)))) >= 0;
        int lastPercent = -1;
        for (int i = 0; i < parts.size(); i++) {
            if (parts.get(i).euro() == null && parts.get(i).percent() != null) {
                lastPercent = i;
            }
        }
        List<BigDecimal> amounts = new ArrayList<>();
        BigDecimal given = BigDecimal.ZERO;
        for (int i = 0; i < parts.size(); i++) {
            Part part = parts.get(i);
            BigDecimal amount;
            if (part.euro() != null) {
                amount = part.euro().setScale(2, RoundingMode.HALF_UP);
            } else if (part.percent() == null) {
                amount = BigDecimal.ZERO.setScale(2);
            } else if (whole && i == lastPercent) {
                amount = rest.subtract(given).setScale(2, RoundingMode.HALF_UP);
            } else if (whole) {
                amount = rest.multiply(part.percent()).divide(percents, 2, RoundingMode.HALF_UP);
            } else {
                amount = rest.multiply(part.percent()).divide(HUNDRED, 2, RoundingMode.HALF_UP);
            }
            if (part.euro() == null) {
                given = given.add(amount);
            }
            amounts.add(amount);
        }
        BigDecimal sum = amounts.stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        return new Distribution(amounts, total.subtract(sum).setScale(2, RoundingMode.HALF_UP));
    }
}
