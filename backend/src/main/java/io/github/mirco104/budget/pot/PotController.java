package io.github.mirco104.budget.pot;

import io.github.mirco104.budget.plan.DueEntries;
import io.github.mirco104.budget.pot.PotOverviewService.AccountParts;
import io.github.mirco104.budget.pot.PotOverviewService.Choices;
import io.github.mirco104.budget.pot.PotOverviewService.RefundRequest;
import jakarta.validation.Valid;
import java.time.LocalDate;
import java.util.List;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Money set aside in saving goals and reserves (section 30.4). */
@RestController
@RequestMapping("/api/pots")
public class PotController {

    private final PotOverviewService service;
    private final DueEntries dueEntries;

    public PotController(PotOverviewService service, DueEntries dueEntries) {
        this.service = service;
        this.dueEntries = dueEntries;
    }

    @GetMapping("/choices")
    public Choices choices(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            @RequestParam(required = false) Long transactionId) {
        dueEntries.enter();
        return service.choices(date, transactionId);
    }

    @GetMapping("/accounts")
    public List<AccountParts> accounts() {
        dueEntries.enter();
        return service.accounts();
    }

    @PostMapping("/refunds")
    public List<AccountParts> refund(@Valid @RequestBody RefundRequest request) {
        // A second click finds nothing open any more
        return dueEntries.locked(() -> service.refund(request));
    }
}
