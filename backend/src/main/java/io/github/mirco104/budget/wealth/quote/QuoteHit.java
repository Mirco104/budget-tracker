package io.github.mirco104.budget.wealth.quote;

import java.math.BigDecimal;

/** Decision 126: one hit of a search in a quote source, e.g. Bitcoin (BTC), with today's price; null without one. */
public record QuoteHit(String key, String name, String symbol, BigDecimal price) {

    QuoteHit withPrice(BigDecimal value) {
        return new QuoteHit(key, name, symbol, value);
    }
}
