package io.github.mirco104.budget.wealth.quote;

import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** Section 28.5: which quote sources are on; without one the app works with prices by hand only. */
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
        return new SourcesResponse(quoteService.names(),
                quoteService.supports(io.github.mirco104.budget.wealth.AssetClass.CRYPTO),
                quoteService.supports(io.github.mirco104.budget.wealth.AssetClass.ETF));
    }
}
