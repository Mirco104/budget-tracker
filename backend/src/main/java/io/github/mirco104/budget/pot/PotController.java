package io.github.mirco104.budget.pot;

import io.github.mirco104.budget.plan.DueEntries;
import io.github.mirco104.budget.pot.PotChoiceService.Choices;
import java.time.LocalDate;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** What a booking can be paid from or be for (section 30.4). */
@RestController
@RequestMapping("/api/pots")
public class PotController {

    private final PotChoiceService service;
    private final DueEntries dueEntries;

    public PotController(PotChoiceService service, DueEntries dueEntries) {
        this.service = service;
        this.dueEntries = dueEntries;
    }

    @GetMapping("/choices")
    public Choices choices(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            @RequestParam(required = false) Long transactionId) {
        dueEntries.enter();
        return service.choices(date, transactionId);
    }
}
