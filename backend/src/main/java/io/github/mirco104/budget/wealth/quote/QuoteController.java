package io.github.mirco104.budget.wealth.quote;

import io.github.mirco104.budget.common.NotFoundException;
import io.github.mirco104.budget.wealth.AssetClass;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Section 28.5: which quote sources are on (without one the app works with prices by hand only), the search in them
 * and today's price of a hit (decision 126).
 */
@RestController
public class QuoteController {

    private final QuoteService quoteService;

    public QuoteController(QuoteService quoteService) {
        this.quoteService = quoteService;
    }

    public record SourcesResponse(List<String> sources, boolean crypto, boolean securities) {
    }

    @GetMapping("/api/quote-sources")
    public SourcesResponse sources() {
        return new SourcesResponse(quoteService.names(), quoteService.supports(AssetClass.CRYPTO),
                quoteService.supports(AssetClass.ETF));
    }

    /** At least two characters; fewer give an empty list. */
    @GetMapping("/api/quotes/search")
    public List<QuoteHit> search(@RequestParam AssetClass assetClass, @RequestParam String q) {
        return quoteService.search(assetClass, q);
    }

    @GetMapping("/api/quotes/lookup")
    public QuoteService.Found lookup(@RequestParam String key) {
        return quoteService.lookup(key).orElseThrow(() -> new NotFoundException("Kein Kurs gefunden."));
    }
}
