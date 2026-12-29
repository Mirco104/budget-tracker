package io.github.mirco104.budget.wealth;

import io.github.mirco104.budget.plan.DueEntries;
import io.github.mirco104.budget.wealth.WealthService.WealthResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The net worth with its parts (section 28, R55). */
@RestController
@RequestMapping("/api/wealth")
public class WealthController {

    private final WealthService wealthService;
    private final DueEntries dueEntries;

    public WealthController(WealthService wealthService, DueEntries dueEntries) {
        this.dueEntries = dueEntries;
        this.wealthService = wealthService;
    }

    @GetMapping
    public WealthResponse today() {
        dueEntries.enter();
        return wealthService.today();
    }
}
