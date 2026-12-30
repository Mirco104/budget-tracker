package io.github.mirco104.budget.wealth;

import io.github.mirco104.budget.wealth.TaxService.TaxRequest;
import io.github.mirco104.budget.wealth.TaxService.TaxResponse;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** Allowance and exemption orders per year (section 28, R67). */
@RestController
public class TaxController {

    private final TaxService service;

    public TaxController(TaxService service) {
        this.service = service;
    }

    @GetMapping("/api/tax/{year}")
    public TaxResponse year(@PathVariable int year) {
        return service.year(year);
    }

    @PutMapping("/api/tax/{year}")
    public TaxResponse save(@PathVariable int year, @Valid @RequestBody TaxRequest request) {
        return service.save(year, request);
    }
}
