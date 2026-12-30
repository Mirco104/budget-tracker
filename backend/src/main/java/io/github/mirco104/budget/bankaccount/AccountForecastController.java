package io.github.mirco104.budget.bankaccount;

import io.github.mirco104.budget.plan.DueEntries;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** The forecast of the accounts (R100 to R103, section 31.8). */
@RestController
public class AccountForecastController {

    private final AccountForecastService forecastService;
    private final DueEntries dueEntries;

    public AccountForecastController(AccountForecastService forecastService, DueEntries dueEntries) {
        this.forecastService = forecastService;
        this.dueEntries = dueEntries;
    }

    @GetMapping("/api/accounts/forecast")
    public AccountForecastResponse forecast() {
        dueEntries.enter();
        return forecastService.forecast();
    }
}
