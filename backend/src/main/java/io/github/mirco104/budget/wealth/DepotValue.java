package io.github.mirco104.budget.wealth;

import io.github.mirco104.budget.bankaccount.AccountBalance;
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

    /** An unchanged value of the holdings: the month is done, but the holdings stay the basis while they give the value (R76). */
    @Column(name = "confirms_holdings", nullable = false)
    private boolean confirmsHoldings;

    // R109: the last booking entered before this value; later ones of the same day are not in it
    @Column(name = "last_transaction_id", nullable = false)
    private long lastTransactionId;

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

    BigDecimal getAmount() {
        return amount;
    }

    boolean isConfirmsHoldings() {
        return confirmsHoldings;
    }

    /** lastTransactionId: the last booking the user has when entering the value (R109). */
    public void set(BigDecimal amount, boolean confirmsHoldings, long lastTransactionId) {
        this.amount = amount;
        this.lastTransactionId = lastTransactionId;
        this.confirmsHoldings = confirmsHoldings;
    }

    public DepotSeries.Entry toEntry() {
        return new DepotSeries.Entry(new AccountBalance.Statement(date, amount, AccountBalance.Holdings.NONE, lastTransactionId),
                confirmsHoldings);
    }
}
