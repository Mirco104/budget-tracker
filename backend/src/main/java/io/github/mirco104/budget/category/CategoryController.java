package io.github.mirco104.budget.category;

import io.github.mirco104.budget.plan.DueEntries;
import jakarta.validation.Valid;
import java.net.URI;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

@RestController
@RequestMapping("/api/categories")
public class CategoryController {

    private final CategoryService categoryService;
    private final DueEntries dueEntries;

    public CategoryController(CategoryService categoryService, DueEntries dueEntries) {
        this.categoryService = categoryService;
        this.dueEntries = dueEntries;
    }

    // month is still accepted for older clients and ignored; categories have no target any more (P3)
    @GetMapping
    public List<CategoryResponse> findAll() {
        return categoryService.findAll();
    }

    // Decision 142: 201 for a new category, 200 when the existing one of that name is used
    @PostMapping
    public ResponseEntity<CategoryResponse> create(@Valid @RequestBody CreateCategoryRequest request) {
        // #317: requests for the same name at the same time, the second one finds the category of the first
        CategoryService.Creation creation = dueEntries.locked(() -> categoryService.create(request));
        if (!creation.isNew()) {
            return ResponseEntity.ok(creation.category());
        }
        URI location = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{id}")
                .buildAndExpand(creation.category().id())
                .toUri();
        return ResponseEntity.created(location).body(creation.category());
    }

    @PutMapping("/{id}")
    public CategoryResponse update(@PathVariable long id, @Valid @RequestBody UpdateCategoryRequest request) {
        return categoryService.update(id, request);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable long id) {
        categoryService.delete(id);
    }
}
