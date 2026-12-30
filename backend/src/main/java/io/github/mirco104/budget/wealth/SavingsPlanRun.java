package io.github.mirco104.budget.wealth;

import io.github.mirco104.budget.user.User;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.UUID;

/** R79, F5: a term of a savings plan confirmed (with its buys) or skipped. */
@Entity
@Table(name = "savings_plan_runs")
public class SavingsPlanRun {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "owner_id", nullable = false)
    private User owner;

    @Column(name = "item_key", nullable = false)
    private UUID itemKey;

    @Column(name = "run_month", nullable = false)
    private LocalDate month;

    // R79: the term; null for a run saved before AP 40, which counts for all terms of the month
    @Column(name = "term_date")
    private LocalDate termDate;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 7)
    private SavingsPlan.RunState state;

    protected SavingsPlanRun() {
    }

    public SavingsPlanRun(User owner, UUID itemKey, LocalDate termDate, SavingsPlan.RunState state) {
        this.owner = owner;
        this.itemKey = itemKey;
        this.month = termDate.withDayOfMonth(1);
        this.termDate = termDate;
        this.state = state;
    }

    public UUID getItemKey() {
        return itemKey;
    }

    public SavingsPlan.Answer toAnswer() {
        return new SavingsPlan.Answer(YearMonth.from(month), termDate, state);
    }

    public SavingsPlan.RunState getState() {
        return state;
    }
}
