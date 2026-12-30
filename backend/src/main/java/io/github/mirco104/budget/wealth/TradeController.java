package io.github.mirco104.budget.wealth;

import io.github.mirco104.budget.wealth.Holdings.TradeKind;
import io.github.mirco104.budget.wealth.TradeService.Preview;
import io.github.mirco104.budget.wealth.TradeService.TradeRequest;
import io.github.mirco104.budget.wealth.TradeService.TradeResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Digits;
import java.math.BigDecimal;
import java.time.LocalDate;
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

/** Buys and sales with their money side, suggested bookings and income of an asset (section 28, R57 to R59, R70). */
@RestController
public class TradeController {

    private final TradeService tradeService;

    public TradeController(TradeService tradeService) {
        this.tradeService = tradeService;
    }

    @GetMapping("/api/security-trades/matches")
    public Preview matches(@RequestParam long assetId, @RequestParam TradeKind kind, @RequestParam LocalDate date,
            @RequestParam @Digits(integer = 11, fraction = 8) BigDecimal units,
            @RequestParam @Digits(integer = 13, fraction = SecurityTrade.PRICE_SCALE) BigDecimal price,
            @RequestParam(required = false) @Digits(integer = 17, fraction = 2) BigDecimal fee,
            @RequestParam(required = false) Long depotAccountId,
            @RequestParam(required = false) Long accountId) {
        return tradeService.preview(assetId, kind, date, units, price, fee, depotAccountId, accountId);
    }

    @PostMapping("/api/security-trades")
    @ResponseStatus(HttpStatus.CREATED)
    public TradeResponse create(@Valid @RequestBody TradeRequest request) {
        return tradeService.create(request);
    }

    @PutMapping("/api/security-trades/{id}")
    public TradeResponse update(@PathVariable long id, @Valid @RequestBody TradeRequest request) {
        return tradeService.update(id, request);
    }

    @DeleteMapping("/api/security-trades/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable long id) {
        tradeService.delete(id);
    }

    public record AssetRef(Long assetId) {
    }

    /** R59: "gehört zu Anlage" of an income booking; assetId null removes it. */
    @PutMapping("/api/transactions/{id}/asset")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void assignIncome(@PathVariable long id, @RequestBody AssetRef ref) {
        tradeService.assignIncome(id, ref.assetId());
    }
}
