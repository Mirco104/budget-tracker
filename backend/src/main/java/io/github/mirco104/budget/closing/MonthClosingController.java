package io.github.mirco104.budget.closing;

import io.github.mirco104.budget.plan.DueEntries;
import java.time.YearMonth;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** P10: the view of a past month (decision 59). */
@RestController
@RequestMapping("/api/month-closings")
public class MonthClosingController {

    private final MonthClosingService service;
    private final DueEntries dueEntries;

    public MonthClosingController(MonthClosingService service, DueEntries dueEntries) {
        this.dueEntries = dueEntries;
        this.service = service;
    }

    @GetMapping("/{month}")
    public MonthClosingService.MonthView view(@PathVariable @DateTimeFormat(pattern = "yyyy-MM") YearMonth month) {
        dueEntries.enter();
        return service.view(month);
    }
}
