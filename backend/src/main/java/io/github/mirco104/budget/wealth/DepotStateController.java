package io.github.mirco104.budget.wealth;

import io.github.mirco104.budget.plan.DueEntries;
import io.github.mirco104.budget.wealth.DepotStateService.HoldingsRequest;
import io.github.mirco104.budget.wealth.DepotStateService.ReconcileRequest;
import io.github.mirco104.budget.wealth.DepotStateService.StateResponse;
import io.github.mirco104.budget.wealth.DepotStateService.TotalsRequest;
import jakarta.validation.Valid;
import java.time.LocalDate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** The state of all depots on a day: holdings, total values and the reconciliation (section 29, R74, R75, R77). */
@RestController
@RequestMapping("/api/depots/state")
public class DepotStateController {

    private final DepotStateService stateService;
    private final DueEntries dueEntries;

    public DepotStateController(DepotStateService stateService, DueEntries dueEntries) {
        this.dueEntries = dueEntries;
        this.stateService = stateService;
    }

    @GetMapping
    public StateResponse state(@RequestParam(required = false) LocalDate date) {
        dueEntries.enter();
        return stateService.state(date);
    }

    @PutMapping("/holdings")
    public StateResponse holdings(@Valid @RequestBody HoldingsRequest request) {
        return stateService.saveHoldings(request);
    }

    @PutMapping("/totals")
    public StateResponse totals(@Valid @RequestBody TotalsRequest request) {
        return stateService.saveTotals(request);
    }

    @PutMapping("/reconcile")
    public StateResponse reconcile(@Valid @RequestBody ReconcileRequest request) {
        return stateService.reconcile(request);
    }
}
