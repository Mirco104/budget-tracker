package io.github.mirco104.budget.closing;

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

/**
 * R95: where the leftover of a month lies since it was moved ("Umbuchung eintragen" or "Nicht nötig"), whether the month
 * is closed or not: positive what came to the account, negative what left it again. It goes with its transfer.
 */
@Entity
@Table(name = "leftover_moves")
public class LeftoverMove {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "owner_id", nullable = false)
    private User owner;

    // The first day of the month
    @Column(name = "closing_month", nullable = false)
    private LocalDate month;

    // Empty when the money lies outside the app
    @Column(name = "account_id")
    private Long accountId;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal amount;

    // Empty for "Nicht nötig"
    @Column(name = "transfer_id")
    private Long transferId;

    protected LeftoverMove() {
    }

    public LeftoverMove(User owner, LocalDate month, Long accountId, BigDecimal amount, Long transferId) {
        this.owner = owner;
        this.month = month;
        this.accountId = accountId;
        this.amount = amount;
        this.transferId = transferId;
    }

    public LocalDate getMonth() {
        return month;
    }

    public Long getAccountId() {
        return accountId;
    }

    public void setAccountId(Long accountId) {
        this.accountId = accountId;
    }

    public BigDecimal getAmount() {
        return amount;
    }
}
