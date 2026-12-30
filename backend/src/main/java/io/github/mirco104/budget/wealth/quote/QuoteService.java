package io.github.mirco104.budget.wealth.quote;

import io.github.mirco104.budget.wealth.AssetClass;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Section 28.5: the quote sources that are on, the key of an asset and the daily fetch into the cache (R61). The sources
 * are asked outside of a transaction, so a slow one holds no connection to the database (decision 233).
 */
@Service
public class QuoteService {

    private static final Logger LOG = LoggerFactory.getLogger(QuoteService.class);

    private final List<QuoteSource> sources;
    private final QuoteRepository quoteRepository;
    private final TransactionTemplate transaction;
    private final Clock clock;

    public QuoteService(List<QuoteSource> sources, QuoteRepository quoteRepository,
            PlatformTransactionManager transactionManager, Clock clock) {
        this.transaction = new TransactionTemplate(transactionManager);
        this.sources = sources;
        this.quoteRepository = quoteRepository;
        this.clock = clock;
    }

    /** The names of the sources that are on, for the attribution and to tell "nur Kurse von Hand". */
    public List<String> names() {
        return sources.stream().map(QuoteSource::name).toList();
    }

    public boolean supports(AssetClass assetClass) {
        return sources.stream().anyMatch(s -> s.supports(assetClass));
    }

    /** The key of an asset at the first source that knows it; empty without one. */
    public Optional<String> keyFor(AssetClass assetClass, String isin, String symbol) {
        return sources.stream().filter(s -> s.supports(assetClass))
                .map(s -> s.keyFor(isin, symbol))
                .filter(k -> k != null)
                .findFirst();
    }

    /** Decision 126: today's price of a key, as shown before an automatic asset is saved. */
    public record Found(String source, BigDecimal price, LocalDate date) {
    }

    /**
     * Decision 126: hits of the sources that know the class, at most ten, with today's price from one request per
     * source; the prices are stored, so the lookup of a chosen hit asks no more. A failing source is left out.
     */
    public List<QuoteHit> search(AssetClass assetClass, String query) {
        String q = query == null ? "" : query.trim();
        if (q.length() < 2) {
            return List.of();
        }
        List<QuoteHit> hits = new java.util.ArrayList<>();
        for (QuoteSource source : sources) {
            if (!source.supports(assetClass)) {
                continue;
            }
            try {
                hits.addAll(withPrices(source, source.search(q).stream().limit(10 - hits.size()).toList()));
            } catch (RuntimeException e) {
                LOG.warn("Kursquelle {} nicht erreichbar: {}", source.name(), e.getMessage());
            }
            if (hits.size() == 10) {
                break;
            }
        }
        return hits;
    }

    /** Today's prices of the hits of one source, in one request; without them the hits stay without a price. */
    private List<QuoteHit> withPrices(QuoteSource source, List<QuoteHit> hits) {
        if (hits.isEmpty()) {
            return hits;
        }
        Map<String, BigDecimal> prices;
        try {
            prices = source.latest(hits.stream().map(QuoteHit::key).collect(java.util.stream.Collectors.toSet()));
        } catch (RuntimeException e) {
            LOG.warn("Kursquelle {} nicht erreichbar: {}", source.name(), e.getMessage());
            return hits;
        }
        store(prices, LocalDate.now(clock));
        return hits.stream().map(h -> h.withPrice(prices.get(h.key()))).toList();
    }

    private void store(Map<String, BigDecimal> prices, LocalDate day) {
        try {
            transaction.executeWithoutResult(status -> prices.forEach((key, price) -> {
                if (key.length() > Quote.MAX_KEY) {
                    return; // a key too long for the table only shows its price, it is not stored
                }
                quoteRepository.findById(new Quote.Key(key, day)).ifPresentOrElse(
                        q -> q.setPrice(price), () -> quoteRepository.save(new Quote(key, day, price)));
            }));
        } catch (DataIntegrityViolationException e) {
            LOG.info("A parallel request stored the prices of {}", day);
        }
    }

    /**
     * Decision 126: today's price of a key; a price already fetched today is used again, otherwise the source is asked
     * and the price is stored. Empty when no source has a price.
     */
    public Optional<Found> lookup(String key) {
        if (key == null || key.isBlank()) {
            return Optional.empty();
        }
        LocalDate today = LocalDate.now(clock);
        Optional<Quote> cached = quoteRepository.findById(new Quote.Key(key, today));
        if (cached.isPresent()) {
            String name = sources.stream().filter(s -> s.owns(key)).map(QuoteSource::name).findFirst()
                    .orElse(String.join(", ", names()));
            return Optional.of(new Found(name, cached.get().getPrice(), today));
        }
        for (QuoteSource source : sources) {
            BigDecimal price;
            try {
                price = source.latest(Set.of(key)).get(key);
            } catch (RuntimeException e) {
                LOG.warn("Kursquelle {} nicht erreichbar: {}", source.name(), e.getMessage());
                continue;
            }
            if (price != null) {
                store(Map.of(key, price), today);
                return Optional.of(new Found(source.name(), price, today));
            }
        }
        return Optional.empty();
    }

    /** Fetches today's prices of the keys and stores them; a failing source is logged and skipped. */
    public int fetch(Set<String> keys) {
        if (keys.isEmpty() || sources.isEmpty()) {
            return 0;
        }
        LocalDate today = LocalDate.now(clock);
        int stored = 0;
        for (QuoteSource source : sources) {
            Map<String, BigDecimal> prices;
            try {
                prices = source.latest(keys);
            } catch (RuntimeException e) {
                LOG.warn("Kursquelle {} nicht erreichbar: {}", source.name(), e.getMessage());
                continue;
            }
            store(prices, today);
            stored += prices.size();
        }
        return stored;
    }
}
