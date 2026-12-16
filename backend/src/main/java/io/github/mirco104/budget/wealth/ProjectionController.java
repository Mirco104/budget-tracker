package io.github.mirco104.budget.wealth;

import io.github.mirco104.budget.wealth.ProjectionService.ProjectionRequest;
import io.github.mirco104.budget.wealth.ProjectionService.ProjectionResponse;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** The forecast and goals of the wealth (section 28, R66); nothing is stored. */
@RestController
public class ProjectionController {

    private final ProjectionService service;

    public ProjectionController(ProjectionService service) {
        this.service = service;
    }

    @PostMapping("/api/projection")
    public ProjectionResponse project(@Valid @RequestBody ProjectionRequest request) {
        return service.project(request);
    }
}
