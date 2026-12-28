package io.github.mirco104.budget.wealth;

import io.github.mirco104.budget.bankaccount.BankAccount;
import io.github.mirco104.budget.user.User;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.LocalDate;

/** R75: the total value of a depot on a day, assets and cash together. */
@Entity
@Table(name = "depot_values")
public class DepotValue {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "owner_id", nullable = false)
    private User owner;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "account_id", nullable = false)
    private BankAccount account;

    @Column(name = "value_date", nullable = false)
    private LocalDate date;

    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal amount;

    /** An unchanged value of the holdings: the month is done, but the holdings stay the basis (R76). */
    @Column(name = "confirms_holdings", nullable = false)
    private boolean confirmsHoldings;

    protected DepotValue() {
    }

    public DepotValue(User owner, BankAccount account, LocalDate date) {
        this.owner = owner;
        this.account = account;
        this.date = date;
    }

    public BankAccount getAccount() {
        return account;
    }

    public LocalDate getDate() {
        return date;
    }

    public boolean isConfirmsHoldings() {
        return confirmsHoldings;
    }

    public void set(BigDecimal amount, boolean confirmsHoldings) {
        this.amount = amount;
        this.confirmsHoldings = confirmsHoldings;
    }

    public NetWorth.Value toValue() {
        return new NetWorth.Value(date, amount);
    }
}
