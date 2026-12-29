package io.github.mirco104.budget.evaluation;

import io.github.mirco104.budget.common.InvalidFieldException;
import io.github.mirco104.budget.plan.DueEntries;
import java.time.YearMonth;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** The Auswertung per stage (R41 to R46, spec section 26.3); without from and to the 12 months before H. */
@RestController
public class EvaluationController {

    private final EvaluationService evaluationService;
    private final DueEntries dueEntries;

    public EvaluationController(EvaluationService evaluationService, DueEntries dueEntries) {
        this.dueEntries = dueEntries;
        this.evaluationService = evaluationService;
    }

    @GetMapping("/api/evaluation")
    public EvaluationResponse evaluation(
            @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM") YearMonth from,
            @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM") YearMonth to)
            throws MissingServletRequestParameterException {
        dueEntries.enter();
        requireBoth(from, to);
        return evaluationService.evaluation(from, to);
    }

    @GetMapping("/api/evaluation/spending")
    public SpendingCalculator.Result spending(
            @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM") YearMonth from,
            @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM") YearMonth to,
            @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM") YearMonth compare)
            throws MissingServletRequestParameterException {
        dueEntries.enter();
        requireBoth(from, to);
        return evaluationService.spending(from, to, compare);
    }

    /** category is the id of a calculation category or "none"; kind is "expense" or "income". */
    @GetMapping("/api/evaluation/bookings")
    public EvaluationService.BookingsResponse bookings(
            @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM") YearMonth from,
            @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM") YearMonth to,
            @RequestParam String category,
            @RequestParam(defaultValue = "expense") String kind)
            throws MissingServletRequestParameterException {
        dueEntries.enter();
        requireBoth(from, to);
        Long categoryId;
        if ("none".equals(category)) {
            categoryId = null;
        } else {
            try {
                categoryId = Long.valueOf(category);
            } catch (NumberFormatException e) {
                throw new InvalidFieldException("category", "Die Kategorie ist ungültig.");
            }
        }
        if (!"expense".equals(kind) && !"income".equals(kind)) {
            throw new InvalidFieldException("kind", "„kind“ muss „expense“ oder „income“ sein.");
        }
        return evaluationService.bookings(from, to, categoryId, "income".equals(kind));
    }

    @GetMapping("/api/evaluation/plan")
    public PlanYearResponse plan() {
        return evaluationService.plan();
    }

    private static void requireBoth(YearMonth from, YearMonth to) throws MissingServletRequestParameterException {
        if ((from == null) != (to == null)) {
            throw new MissingServletRequestParameterException(from == null ? "from" : "to", "YearMonth");
        }
    }
}
