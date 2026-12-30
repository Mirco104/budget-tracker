package io.github.mirco104.budget.wealth;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * R60: an asset in one depot on a day, or over all its depots when depotAccountId is null (decision 127); depots lists the
 * units per depot. value is units × last price; without a price the cost counts and priceMissing
 * is set. performance = value − cost and returnRate = performance ÷ cost in percent (both not realized); income is the sum of the income
 * bookings that belong to the asset (R59).
 */
public record Position(
        long id, String name, String isin, String symbol, AssetClass assetClass, Integer sri, Integer kidSri,
        SriSource sriSource, PriceMode priceMode, Long depotAccountId, String depotName, BigDecimal units,
        BigDecimal cost, BigDecimal averagePrice, BigDecimal price, LocalDate priceDate, BigDecimal value,
        boolean priceMissing, BigDecimal performance, BigDecimal returnRate, BigDecimal realized, BigDecimal income,
        java.util.List<DepotUnits> depots) {

    /** Decision 127: the units of an asset in one depot. */
    public record DepotUnits(long depotAccountId, String depotName, BigDecimal units) {
    }
}
