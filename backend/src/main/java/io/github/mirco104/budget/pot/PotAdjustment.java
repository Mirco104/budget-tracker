package io.github.mirco104.budget.pot;

import io.github.mirco104.budget.goal.SavingGoal;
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
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/**
 * R88, R97 (section 30.3): an entry of a saving goal or a reserve that is no booking: the opening stand, a change by hand
 * or the difference of the take-over. amount has a sign; it is null only until PotConversion worked out the difference
 * to the remembered stand.
 */
@Entity
@Table(name = "pot_adjustments")
public class PotAdjustment {

    public enum Kind {
        OPENING, MANUAL, TAKEN_OVER
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "owner_id", nullable = false)
    private User owner;

    // Either the saving goal or the item key of the reserve
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "saving_goal_id")
    private SavingGoal savingGoal;

    private UUID itemKey;

    @Column(name = "entry_date", nullable = false)
    private LocalDate date;

    @Column(precision = 12, scale = 2)
    private BigDecimal amount;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private Kind kind;

    @Column(precision = 12, scale = 2)
    private BigDecimal pendingStand;

    protected PotAdjustment() {
    }

    public PotAdjustment(User owner, SavingGoal savingGoal, LocalDate date, Kind kind, BigDecimal amount) {
        this.owner = owner;
        this.savingGoal = savingGoal;
        this.date = date;
        this.kind = kind;
        this.amount = amount;
    }

    /** R97: the difference to the remembered stand is known, and from which day it counts. */
    void takeOver(LocalDate day, BigDecimal difference) {
        this.date = day;
        this.amount = difference;
        this.pendingStand = null;
    }

    public Long getId() {
        return id;
    }

    public SavingGoal getSavingGoal() {
        return savingGoal;
    }

    public UUID getItemKey() {
        return itemKey;
    }

    public LocalDate getDate() {
        return date;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public Kind getKind() {
        return kind;
    }

    public BigDecimal getPendingStand() {
        return pendingStand;
    }
}
