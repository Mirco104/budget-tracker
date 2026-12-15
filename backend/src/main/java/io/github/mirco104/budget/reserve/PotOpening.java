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

/**
 * Decision E41: the take-over of a saving goal ("G:<id>") or a reserve on a savings account ("R:<item key>") into a pot.
 * From then on its stand comes only from transfers; transaction is the opening transfer (null for 0 € or deleted).
 */
@Entity
@Table(name = "pot_openings")
public class PotOpening {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "owner_id")
    private User owner;

    @Column(nullable = false, length = 64)
    private String pot;

    @Column(name = "opened_on", nullable = false)
    private LocalDate openedOn;

    // The newest booking id at the take-over; the goal's saving bookings after it go into the pot
    @Column(name = "last_transaction_id")
    private Long lastTransactionId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "transaction_id")
    private Transaction transaction;

    protected PotOpening() {
    }

    public PotOpening(User owner, String pot, LocalDate openedOn, Long lastTransactionId, Transaction transaction) {
        this.owner = owner;
        this.pot = pot;
        this.openedOn = openedOn;
        this.lastTransactionId = lastTransactionId;
        this.transaction = transaction;
    }

    public String getPot() {
        return pot;
    }

    public LocalDate getOpenedOn() {
        return openedOn;
    }

    public Long getLastTransactionId() {
        return lastTransactionId;
    }

    public Transaction getTransaction() {
        return transaction;
    }

    public void clearTransaction() {
        this.transaction = null;
    }
}
