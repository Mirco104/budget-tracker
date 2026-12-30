package io.github.mirco104.budget.wealth;

import io.github.mirco104.budget.wealth.Holdings.TradeKind;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.UUID;

/** US16: the wealth part of the export (decision 230); accounts, assets and banks by name, plans by itemKey. */
public record WealthExport(
        List<AssetExport> assets,
        List<TradeExport> trades,
        List<DepotValueExport> depotValues,
        List<ItemExport> items,
        List<SplitExport> savingsPlanSplits,
        List<RunExport> savingsPlanRuns,
        List<AllowanceExport> taxAllowances,
        List<OrderExport> exemptionOrders) {

    /** prices are the ones entered by hand (R61). */
    public record AssetExport(String name, String isin, String symbol, AssetClass assetClass, Integer sri, Integer kidSri,
            SriSource sriSource, PriceMode priceMode, String sourceKey, boolean archived, List<DatedAmount> prices) {
    }

    public record DatedAmount(LocalDate date, BigDecimal amount) {
    }

    /** savingsPlanRun is the term of the savings plan the purchase belongs to, null without one. */
    public record TradeExport(LocalDate date, TradeKind kind, String asset, String depot, BigDecimal units,
            BigDecimal price, BigDecimal amount, BigDecimal fee, boolean booked, RunExport savingsPlanRun) {
    }

    /** R75, R76: confirmsHoldings is the unchanged value of the holdings. */
    public record DepotValueExport(String depot, LocalDate date, BigDecimal amount, boolean confirmsHoldings) {
    }

    /** R68: a real asset or a debt with its values; linkedItem is the real asset of a debt. */
    public record ItemExport(String name, WealthItemKind kind, WealthItemClass itemClass, String linkedItem,
            boolean archived, List<DatedAmount> values) {
    }

    public record SplitExport(UUID itemKey, LocalDate validFrom, LocalDate validTo, String asset, BigDecimal amount) {
    }

    /** term is null for a run saved before AP 40, which counts for the whole month. */
    public record RunExport(UUID itemKey, YearMonth month, LocalDate term, SavingsPlan.RunState state) {
    }

    public record AllowanceExport(int year, BigDecimal amount) {
    }

    public record OrderExport(int year, String bank, BigDecimal amount, BigDecimal brokerUsed, LocalDate brokerDate) {
    }
}
