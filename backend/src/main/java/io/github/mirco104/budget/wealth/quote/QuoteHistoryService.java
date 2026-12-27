package io.github.mirco104.budget.wealth.quote;

import io.github.mirco104.budget.wealth.AssetRepository;
import io.github.mirco104.budget.wealth.Valuation.Price;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Decision 128: loads the history of a coin once for all users, in the background. The request to the history source
 * runs outside a transaction; only the storing runs in one.
 */
@Service
public class QuoteHistoryService {

    private static final Logger LOG = LoggerFactory.getLogger(QuoteHistoryService.class);
    static final int PER_RUN = 5;

    private final List<HistorySource> sources;
    private final AssetRepository assetRepository;
    private final QuoteRepository quoteRepository;
    private final QuoteHistoryRepository historyRepository;
    private final TransactionTemplate transaction;
    private final Clock clock;

    public QuoteHistoryService(List<HistorySource> sources, AssetRepository assetRepository,
            QuoteRepository quoteRepository, QuoteHistoryRepository historyRepository,
            PlatformTransactionManager transactionManager, Clock clock) {
        this.sources = sources;
        this.assetRepository = assetRepository;
        this.quoteRepository = quoteRepository;
        this.historyRepository = historyRepository;
        this.transaction = new TransactionTemplate(transactionManager);
        this.clock = clock;
    }

    /** The names of the history sources that are on, for the attribution. */
    public List<String> names() {
        return sources.stream().map(HistorySource::name).toList();
    }

    /** Name of the source of an origin, e.g. KRAKEN -> Kraken; the origin itself when the source is off. */
    public String nameOf(String origin) {
        return sources.stream().filter(s -> s.origin().equals(origin)).map(HistorySource::name).findFirst()
                .orElse(origin.charAt(0) + origin.substring(1).toLowerCase(java.util.Locale.ROOT));
    }

    /** Loads the history of up to five coins that have none yet (or failed before today). */
    public void loadPending() {
        if (sources.isEmpty()) {
            return;
        }
        LocalDate today = LocalDate.now(clock);
        Map<String, QuoteHistory> known = historyRepository.findAll().stream()
                .collect(Collectors.toMap(QuoteHistory::getSourceKey, Function.identity()));
        assetRepository.findAutomaticCryptoSourceKeys().stream()
                .filter(key -> {
                    QuoteHistory h = known.get(key);
                    return h == null || h.getStatus() == QuoteHistory.Status.FAILED && h.getCheckedOn().isBefore(today);
                })
                .sorted()
                .limit(PER_RUN)
                .forEach(key -> load(key, today));
    }

    void load(String key, LocalDate today) {
        HistorySource source = sources.get(0);
        List<Quote> own = quoteRepository.findOwnByKeyNewestFirst(key);
        if (own.isEmpty()) {
            return; // without today's price of the source there is nothing to check against; asked again later
        }
        BigDecimal latest = own.get(0).getPrice();
        Optional<HistorySource.History> history = Optional.empty();
        try {
            for (String symbol : assetRepository.findSymbolsOfSourceKey(key)) {
                history = source.history(symbol);
                if (history.isPresent()) {
                    break;
                }
            }
        } catch (RuntimeException e) {
            LOG.warn("Kursverlauf {} nicht erreichbar: {}", source.name(), e.getMessage());
            save(new QuoteHistory(key, QuoteHistory.Status.FAILED, null, today), List.of(), key, source);
            return;
        }
        if (history.isEmpty()) {
            save(new QuoteHistory(key, QuoteHistory.Status.NONE, null, today), List.of(), key, source);
            return;
        }
        List<Price> prices = HistoryMerge.merge(history.get().daily(), history.get().weekly(),
                quoteRepository.findFirstOwnDate(key), latest, today);
        QuoteHistory.Status status = prices.isEmpty() ? QuoteHistory.Status.NONE : QuoteHistory.Status.LOADED;
        save(new QuoteHistory(key, status, history.get().pair(), today), prices, key, source);
    }

    private void save(QuoteHistory history, List<Price> prices, String key, HistorySource source) {
        transaction.executeWithoutResult(status -> {
            for (Price p : prices) {
                if (!quoteRepository.existsById(new Quote.Key(key, p.date()))) {
                    quoteRepository.save(new Quote(key, p.date(), p.price(), source.origin()));
                }
            }
            historyRepository.save(history);
        });
    }
}
