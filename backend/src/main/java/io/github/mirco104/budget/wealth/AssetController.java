package io.github.mirco104.budget.wealth;

import io.github.mirco104.budget.wealth.AssetService.AssetDetail;
import io.github.mirco104.budget.wealth.AssetService.CreateAssetRequest;
import io.github.mirco104.budget.wealth.AssetService.PriceRequest;
import io.github.mirco104.budget.wealth.AssetService.UpdateAssetRequest;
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

/** Assets with their positions, prices by hand and trades (section 28, R56, R57, R60, R61). */
@RestController
@RequestMapping("/api/assets")
public class AssetController {

    private final AssetService assetService;

    public AssetController(AssetService assetService) {
        this.assetService = assetService;
    }

    @GetMapping
    public List<Position> findAll() {
        return assetService.findAll();
    }

    @GetMapping("/{id}")
    public AssetDetail find(@PathVariable long id) {
        return assetService.find(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public AssetDetail create(@Valid @RequestBody CreateAssetRequest request) {
        return assetService.create(request);
    }

    @PutMapping("/{id}")
    public AssetDetail update(@PathVariable long id, @Valid @RequestBody UpdateAssetRequest request) {
        return assetService.update(id, request);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable long id) {
        assetService.delete(id);
    }

    @PostMapping("/{id}/prices")
    public AssetDetail addPrice(@PathVariable long id, @Valid @RequestBody PriceRequest request) {
        return assetService.addPrice(id, request);
    }

    @DeleteMapping("/{id}/prices/{priceId}")
    public AssetDetail deletePrice(@PathVariable long id, @PathVariable long priceId) {
        return assetService.deletePrice(id, priceId);
    }

    @DeleteMapping("/{id}/trades/{tradeId}")
    public AssetDetail deleteTrade(@PathVariable long id, @PathVariable long tradeId) {
        return assetService.deleteTrade(id, tradeId);
    }
}
