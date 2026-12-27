package io.github.mirco104.budget.wealth.quote;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Decision 128: every minute the history of up to five coins without one; nobody waits for it. */
@Component
public class QuoteHistoryJob {

    private final QuoteHistoryService historyService;

    public QuoteHistoryJob(QuoteHistoryService historyService) {
        this.historyService = historyService;
    }

    @Scheduled(fixedDelayString = "${app.quotes.history.delay:60000}",
            initialDelayString = "${app.quotes.history.delay:60000}")
    public void run() {
        historyService.loadPending();
    }
}
