package io.github.mirco104.budget.wealth;

import io.github.mirco104.budget.user.User;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.io.Serializable;
import java.math.BigDecimal;

/** R67: the allowance of a user for a year (Sparer-Pauschbetrag, a setting). */
@Entity
@Table(name = "tax_allowances")
@IdClass(TaxAllowance.Key.class)
public class TaxAllowance {

    public record Key(Long owner, Integer year) implements Serializable {
    }

    @Id
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "owner_id", nullable = false)
    private User owner;

    @Id
    @Column(name = "tax_year", nullable = false)
    private Integer year;

    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal amount;

    protected TaxAllowance() {
    }

    public TaxAllowance(User owner, int year, BigDecimal amount) {
        this.owner = owner;
        this.year = year;
        this.amount = amount;
    }

    int getYear() {
        return year;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public void setAmount(BigDecimal amount) {
        this.amount = amount;
    }
}
