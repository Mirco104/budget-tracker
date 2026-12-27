package io.github.mirco104.budget.wealth;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.List;

/**
 * R67: the use of an exemption order per bank and year. Used is the value from the broker (with its date), else the
 * estimate = income + gains of sales (average cost, K3) on the accounts and depots of the bank, never below 0; without
 * partial exemption and advance lump sum. Hints: the orders add up to more than the allowance; used is above the
 * order. No tax calculation.
 */
public final class AllowanceEstimate {

    public record Bank(Long bankId, String bank, BigDecimal order, BigDecimal income, BigDecimal gains, BigDecimal estimate,
            BigDecimal broker, LocalDate brokerDate, BigDecimal used, boolean fromBroker, boolean aboveOrder) {
    }

    private AllowanceEstimate() {
    }

    public static Bank bank(Long bankId, String bank, BigDecimal order, BigDecimal income, BigDecimal gains, BigDecimal broker,
            LocalDate brokerDate) {
        BigDecimal estimate = income.add(gains).max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);
        BigDecimal used = broker != null ? broker.setScale(2, RoundingMode.HALF_UP) : estimate;
        boolean above = order != null && used.compareTo(order) > 0;
        return new Bank(bankId, bank, order, money(income), money(gains), estimate, broker, brokerDate, used, broker != null,
                above);
    }

    public static BigDecimal orders(List<Bank> banks) {
        return banks.stream().map(Bank::order).filter(o -> o != null).reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(2, RoundingMode.HALF_UP);
    }

    public static boolean aboveAllowance(List<Bank> banks, BigDecimal allowance) {
        return orders(banks).compareTo(allowance) > 0;
    }

    private static BigDecimal money(BigDecimal value) {
        return value.setScale(2, RoundingMode.HALF_UP);
    }
}
