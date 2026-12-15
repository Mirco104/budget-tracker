package io.github.mirco104.budget.reserve;

import io.github.mirco104.budget.transaction.Transaction;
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
import java.time.LocalDate;
import java.util.UUID;

/** R52: a month whose automatic rate into a reserve was handled; without a transaction it was 0 or deleted. */
@Entity
@Table(name = "reserve_rates")
public class ReserveRate {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "owner_id")
    private User owner;

    @Column(name = "item_key", nullable = false)
    private UUID itemKey;

    @Column(name = "rate_month", nullable = false)
    private LocalDate rateMonth;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "transaction_id")
    private Transaction transaction;

    protected ReserveRate() {
    }

    public ReserveRate(User owner, UUID itemKey, LocalDate rateMonth, Transaction transaction) {
        this.owner = owner;
        this.itemKey = itemKey;
        this.rateMonth = rateMonth;
        this.transaction = transaction;
    }

    public UUID getItemKey() {
        return itemKey;
    }

    public LocalDate getRateMonth() {
        return rateMonth;
    }

    public Transaction getTransaction() {
        return transaction;
    }

    /** R52: the rate was deleted; the month stays handled so it is not booked again. */
    public void clearTransaction() {
        this.transaction = null;
    }
}
