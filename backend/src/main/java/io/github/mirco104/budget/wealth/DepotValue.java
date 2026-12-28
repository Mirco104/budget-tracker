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

    protected DepotValue() {
    }

    public DepotValue(User owner, BankAccount account, LocalDate date, BigDecimal amount) {
        this.owner = owner;
        this.account = account;
        this.date = date;
        this.amount = amount;
    }

    public BankAccount getAccount() {
        return account;
    }

    public LocalDate getDate() {
        return date;
    }

    public void setAmount(BigDecimal amount) {
        this.amount = amount;
    }

    public NetWorth.Value toValue() {
        return new NetWorth.Value(date, amount);
    }
}
