package io.github.mirco104.budget.wealth.quote;

import io.github.mirco104.budget.wealth.Valuation.Price;
import java.util.List;
import java.util.Optional;

/** Decision 128: a free source of past prices in euro for a coin symbol, used only for the days before the seam. */
public interface HistorySource {

    /** Shown under the price chart and in the attribution, e.g. "Kraken". */
    String name();

    /** Stored as origin of the prices, e.g. KRAKEN. */
    String origin();

    /** The pair, daily and weekly closing prices of a symbol; empty without a pair. Throws when not reachable. */
    Optional<History> history(String symbol);

    record History(String pair, List<Price> daily, List<Price> weekly) {
    }
}
