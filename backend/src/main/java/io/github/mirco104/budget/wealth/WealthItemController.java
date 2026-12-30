package io.github.mirco104.budget.wealth;

import io.github.mirco104.budget.wealth.WealthItemService.CreateItemRequest;
import io.github.mirco104.budget.wealth.WealthItemService.ItemResponse;
import io.github.mirco104.budget.wealth.WealthItemService.UpdateItemRequest;
import io.github.mirco104.budget.wealth.WealthItemService.ValueRequest;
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

/** Real assets and debts (section 28, R68). */
@RestController
@RequestMapping("/api/wealth-items")
public class WealthItemController {

    private final WealthItemService itemService;

    public WealthItemController(WealthItemService itemService) {
        this.itemService = itemService;
    }

    @GetMapping
    public List<ItemResponse> findAll() {
        return itemService.findAll();
    }

    @GetMapping("/{id}")
    public ItemResponse find(@PathVariable long id) {
        return itemService.find(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ItemResponse create(@Valid @RequestBody CreateItemRequest request) {
        return itemService.create(request);
    }

    @PutMapping("/{id}")
    public ItemResponse update(@PathVariable long id, @Valid @RequestBody UpdateItemRequest request) {
        return itemService.update(id, request);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable long id) {
        itemService.delete(id);
    }

    @PostMapping("/{id}/values")
    public ItemResponse addValue(@PathVariable long id, @Valid @RequestBody ValueRequest request) {
        return itemService.addValue(id, request);
    }

    @DeleteMapping("/{id}/values/{valueId}")
    public ItemResponse deleteValue(@PathVariable long id, @PathVariable long valueId) {
        return itemService.deleteValue(id, valueId);
    }
}
