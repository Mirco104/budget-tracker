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
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Section 28.5: the quote sources that are on, the key of an asset and the daily fetch into the cache (R61). */
@Service
public class QuoteService {

    private static final Logger LOG = LoggerFactory.getLogger(QuoteService.class);

    private final List<QuoteSource> sources;
    private final QuoteRepository quoteRepository;
    private final Clock clock;

    public QuoteService(List<QuoteSource> sources, QuoteRepository quoteRepository, Clock clock) {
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

    /** Fetches today's prices of the keys and stores them; a failing source is logged and skipped. */
    @Transactional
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
            for (Map.Entry<String, BigDecimal> entry : prices.entrySet()) {
                quoteRepository.findById(new Quote.Key(entry.getKey(), today)).ifPresentOrElse(
                        q -> q.setPrice(entry.getValue()),
                        () -> quoteRepository.save(new Quote(entry.getKey(), today, entry.getValue())));
                stored++;
            }
        }
        return stored;
    }
}
