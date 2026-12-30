package io.github.mirco104.budget.wealth.quote;

import io.github.mirco104.budget.wealth.AssetClass;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Section 28.5: a free quote source (F2: only sources that are surely free; a paid one only after the user's explicit
 * OK). Each source is its own adapter, on only with its switch in .env. It is asked only for keys and search words,
 * never with units or users.
 */
public interface QuoteSource {

    /** The name shown as attribution, e.g. "CoinGecko". */
    String name();

    boolean supports(AssetClass assetClass);

    /** The key of an asset at this source (e.g. COINGECKO:bitcoin), null when the source does not know it. */
    String keyFor(String isin, String symbol);

    /** The latest prices in euro per key; keys of other sources are left out. */
    Map<String, BigDecimal> latest(Set<String> keys);

    /** Decision 126: whether a key belongs to this source. */
    default boolean owns(String key) {
        return false;
    }

    /** Decision 126: assets of this source whose name or symbol matches, best first; empty without a search. */
    default List<QuoteHit> search(String query) {
        return List.of();
    }
}
