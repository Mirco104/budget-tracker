package io.github.mirco104.budget.bankaccount;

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
import java.util.Map;
import java.util.Set;

/** A balance of an account from the bank at the end of a day (P11), entered by hand. */
@Entity
@Table(name = "account_balances")
public class BankStatement {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "owner_id", nullable = false)
    private User owner;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "account_id", nullable = false)
    private BankAccount account;

    @Column(name = "balance_date", nullable = false)
    private LocalDate date;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal amount;

    protected BankStatement() {
    }

    public BankStatement(User owner, BankAccount account, LocalDate date) {
        this.owner = owner;
        this.account = account;
        this.date = date;
    }

    public void setAmount(BigDecimal amount) {
        this.amount = amount;
    }

    public Long getId() {
        return id;
    }

    public BankAccount getAccount() {
        return account;
    }

    public LocalDate getDate() {
        return date;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public AccountBalance.Statement statement() {
        return new AccountBalance.Statement(date, amount);
    }

    /** holdingDays are the days with a holding per depot (R43). */
    public AccountBalance.Statement statement(Map<Long, Set<LocalDate>> holdingDays) {
        Set<LocalDate> days = holdingDays.getOrDefault(account.getId(), Set.of());
        return new AccountBalance.Statement(date, amount, days.isEmpty() ? AccountBalance.Holdings.NONE
                : days.contains(date) ? AccountBalance.Holdings.SAME_DAY : AccountBalance.Holdings.OTHER_DAY);
    }
}
