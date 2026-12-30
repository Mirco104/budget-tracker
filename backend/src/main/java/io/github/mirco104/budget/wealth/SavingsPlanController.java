package io.github.mirco104.budget.wealth;

import io.github.mirco104.budget.plan.DueEntries;
import io.github.mirco104.budget.wealth.SavingsPlanService.DistributionBuysRequest;
import io.github.mirco104.budget.wealth.SavingsPlanService.DistributionRequest;
import io.github.mirco104.budget.wealth.SavingsPlanService.DistributionResponse;
import io.github.mirco104.budget.wealth.SavingsPlanService.PlanRequest;
import io.github.mirco104.budget.wealth.SavingsPlanService.PlanResponse;
import io.github.mirco104.budget.wealth.SavingsPlanService.RunRequest;
import jakarta.validation.Valid;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Savings plans with split and runs, the flow and the one-time investment (sections 28 and 29, R65, R79 to R82). */
@RestController
public class SavingsPlanController {

    private final SavingsPlanService service;
    private final DueEntries dueEntries;

    public SavingsPlanController(SavingsPlanService service, DueEntries dueEntries) {
        this.dueEntries = dueEntries;
        this.service = service;
    }

    @GetMapping("/api/savings-plans")
    public List<PlanResponse> list() {
        dueEntries.enter();
        return service.list();
    }

    /** R81: where the money saved in the month goes: savings plans, saving goals and reserves. */
    @GetMapping("/api/savings-plans/flow")
    public SavingsPlanService.FlowResponse flow() {
        dueEntries.enter();
        return service.flow();
    }

    @PostMapping("/api/savings-plans")
    @ResponseStatus(HttpStatus.CREATED)
    public List<PlanResponse> create(@Valid @RequestBody PlanRequest request) {
        return service.create(request);
    }

    @PutMapping("/api/savings-plans/{itemKey}")
    public List<PlanResponse> update(@PathVariable UUID itemKey, @Valid @RequestBody PlanRequest request) {
        return service.update(itemKey, request);
    }

    /** R80: "Nicht mehr investieren"; the saving item stays in the plan. */
    @DeleteMapping("/api/savings-plans/{itemKey}")
    public List<PlanResponse> remove(@PathVariable UUID itemKey, @RequestParam(required = false) Long targetAccountId) {
        return service.remove(itemKey, targetAccountId);
    }

    @PostMapping("/api/savings-plans/{itemKey}/runs")
    public List<PlanResponse> run(@PathVariable UUID itemKey, @Valid @RequestBody RunRequest request) {
        return service.run(itemKey, request);
    }

    /** F5: opens a skipped run again, by the date of its term. */
    @DeleteMapping("/api/savings-plans/{itemKey}/runs/{date}")
    public List<PlanResponse> undoSkip(@PathVariable UUID itemKey, @PathVariable LocalDate date) {
        return service.undoSkip(itemKey, date);
    }

    @PostMapping("/api/distribution")
    public DistributionResponse distribute(@Valid @RequestBody DistributionRequest request) {
        return service.distribute(request);
    }

    /** R82: the purchases of a one-time investment, all or none. */
    @PostMapping("/api/distribution/buys")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void buyDistribution(@Valid @RequestBody DistributionBuysRequest request) {
        service.buyDistribution(request);
    }
}
