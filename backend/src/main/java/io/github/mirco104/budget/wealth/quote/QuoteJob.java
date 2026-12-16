package io.github.mirco104.budget.wealth.quote;

import io.github.mirco104.budget.wealth.AssetRepository;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Section 28.5: once a day the closing prices of all automatic assets of all users, asked only by key. */
@Component
public class QuoteJob {

    private final QuoteService quoteService;
    private final AssetRepository assetRepository;

    public QuoteJob(QuoteService quoteService, AssetRepository assetRepository) {
        this.quoteService = quoteService;
        this.assetRepository = assetRepository;
    }

    @Scheduled(cron = "${app.quotes.cron:0 30 22 * * *}")
    public void run() {
        quoteService.fetch(assetRepository.findAutomaticSourceKeys());
    }
}
