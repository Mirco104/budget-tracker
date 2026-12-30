package io.github.mirco104.budget.goal;

import io.github.mirco104.budget.goal.SavingGoalService.DeletedResponse;
import io.github.mirco104.budget.goal.SavingGoalService.GoalRequest;
import io.github.mirco104.budget.goal.SavingGoalService.GoalResponse;
import io.github.mirco104.budget.goal.SavingGoalService.PreviewRequest;
import io.github.mirco104.budget.goal.SavingGoalService.PreviewResponse;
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

/** Saving goals (R98, R99, R102; section 31.8). */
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

    /** R102: what the values of the dialog would leave free; changes nothing. */
    @PostMapping("/preview")
    public PreviewResponse preview(@Valid @RequestBody PreviewRequest request) {
        dueEntries.enter();
        return goalService.preview(request);
    }

    /** R98: deletes the goal or hides it when it has a history; its Sparraten go on. */
    @DeleteMapping("/{id}")
    public DeletedResponse delete(@PathVariable long id) {
        return goalService.delete(id);
    }
}
