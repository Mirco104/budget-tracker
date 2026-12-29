package io.github.mirco104.budget.wealth;

import io.github.mirco104.budget.plan.DueEntries;
import io.github.mirco104.budget.wealth.WealthAnalysisService.AllocationResponse;
import io.github.mirco104.budget.wealth.WealthAnalysisService.HistoryResponse;
import io.github.mirco104.budget.wealth.WealthAnalysisService.SelectionRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Allocation, selection and history of the wealth (section 28, R62 to R64). */
@RestController
public class WealthAnalysisController {

    private final WealthAnalysisService analysisService;
    private final DueEntries dueEntries;

    public WealthAnalysisController(WealthAnalysisService analysisService, DueEntries dueEntries) {
        this.dueEntries = dueEntries;
        this.analysisService = analysisService;
    }

    @GetMapping("/api/wealth/allocation")
    public AllocationResponse allocation(@RequestParam(defaultValue = "CLASS") AllocationBy by) {
        dueEntries.enter();
        return analysisService.allocation(by);
    }

    @PutMapping("/api/settings/allocation")
    public AllocationResponse select(@RequestBody SelectionRequest request,
            @RequestParam(defaultValue = "CLASS") AllocationBy by) {
        return analysisService.select(request, by);
    }

    @GetMapping("/api/wealth/history")
    public HistoryResponse history(@RequestParam(defaultValue = "Y1") HistoryPeriod period,
            @RequestParam(defaultValue = "false") boolean subtractDebts) {
        dueEntries.enter();
        return analysisService.history(period, subtractDebts);
    }
}
