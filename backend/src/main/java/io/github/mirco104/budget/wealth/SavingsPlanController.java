package io.github.mirco104.budget.wealth;

import io.github.mirco104.budget.wealth.SavingsPlanService.DistributionRequest;
import io.github.mirco104.budget.wealth.SavingsPlanService.DistributionResponse;
import io.github.mirco104.budget.wealth.SavingsPlanService.PlanResponse;
import io.github.mirco104.budget.wealth.SavingsPlanService.RunRequest;
import io.github.mirco104.budget.wealth.SavingsPlanService.SplitRequest;
import jakarta.validation.Valid;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** Savings plans, their split and runs, and the one-time investment (section 28, R65). */
@RestController
public class SavingsPlanController {

    private final SavingsPlanService service;

    public SavingsPlanController(SavingsPlanService service) {
        this.service = service;
    }

    @GetMapping("/api/savings-plans")
    public List<PlanResponse> list() {
        return service.list();
    }

    /** R65, R69: where the Sparrate of the month flows, with the Spartöpfe (R51). */
    @GetMapping("/api/savings-plans/flow")
    public SavingsPlanService.FlowResponse flow() {
        return service.flow();
    }

    @PutMapping("/api/savings-plans/{itemKey}/split")
    public List<PlanResponse> split(@PathVariable UUID itemKey, @Valid @RequestBody SplitRequest request) {
        return service.split(itemKey, request);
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
}
