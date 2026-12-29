package io.github.mirco104.budget.goal;

import io.github.mirco104.budget.goal.SavingGoalService.DeletedResponse;
import io.github.mirco104.budget.goal.SavingGoalService.GoalRequest;
import io.github.mirco104.budget.goal.SavingGoalService.GoalResponse;
import io.github.mirco104.budget.goal.SavingGoalService.HistoryLine;
import io.github.mirco104.budget.goal.SavingGoalService.StandRequest;
import io.github.mirco104.budget.plan.DueEntries;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Saving goals (R87, R88, R96; section 30.4). */
@RestController
@RequestMapping("/api/saving-goals")
public class SavingGoalController {

    private final SavingGoalService goalService;
    private final DueEntries dueEntries;

    public SavingGoalController(SavingGoalService goalService, DueEntries dueEntries) {
        this.dueEntries = dueEntries;
        this.goalService = goalService;
    }

    @GetMapping
    public List<GoalResponse> findAll() {
        dueEntries.enter();
        return goalService.findAll();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public GoalResponse create(@Valid @RequestBody GoalRequest request) {
        return goalService.create(request);
    }

    @PutMapping("/{id}")
    public GoalResponse update(@PathVariable long id, @Valid @RequestBody GoalRequest request) {
        return goalService.update(id, request);
    }

    @GetMapping("/{id}/history")
    public List<HistoryLine> history(@PathVariable long id) {
        dueEntries.enter();
        return goalService.history(id);
    }

    /** "Stand ändern" (R88). */
    @PutMapping("/{id}/stand")
    public GoalResponse changeStand(@PathVariable long id, @Valid @RequestBody StandRequest request) {
        return goalService.changeStand(id, request.amount());
    }

    /** R96: deletes the goal or hides it when it has a history. */
    @DeleteMapping("/{id}")
    public DeletedResponse delete(@PathVariable long id) {
        return goalService.delete(id);
    }
}
