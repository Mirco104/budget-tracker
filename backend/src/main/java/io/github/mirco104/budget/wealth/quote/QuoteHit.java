package io.github.mirco104.budget.wealth.quote;

/** Decision 126: one hit of a search in a quote source, e.g. Bitcoin (BTC), rank 1; rank is null when unknown. */
public record QuoteHit(String key, String name, String symbol, Integer rank) {
}
