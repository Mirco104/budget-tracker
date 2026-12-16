package io.github.mirco104.budget.wealth;

import io.github.mirco104.budget.wealth.WealthService.WealthResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The net worth with its parts (section 28, R55). */
@RestController
@RequestMapping("/api/wealth")
public class WealthController {

    private final WealthService wealthService;

    public WealthController(WealthService wealthService) {
        this.wealthService = wealthService;
    }

    @GetMapping
    public WealthResponse today() {
        return wealthService.today();
    }
}
