package io.github.mirco104.budget.wealth.quote;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDate;

/** Decision 128: whether the history of a key is loaded, so it is asked for only once; shared by all users. */
@Entity
@Table(name = "quote_histories")
public class QuoteHistory {

    /** LOADED: prices stored; NONE: the history source has no matching pair; FAILED: try again the next day. */
    public enum Status { LOADED, NONE, FAILED }

    @Id
    @Column(name = "source_key", length = 120)
    private String sourceKey;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private Status status;

    @Column(length = 20)
    private String pair;

    @Column(name = "checked_on", nullable = false)
    private LocalDate checkedOn;

    protected QuoteHistory() {
    }

    public QuoteHistory(String sourceKey, Status status, String pair, LocalDate checkedOn) {
        this.sourceKey = sourceKey;
        this.status = status;
        this.pair = pair;
        this.checkedOn = checkedOn;
    }

    public String getSourceKey() {
        return sourceKey;
    }

    public Status getStatus() {
        return status;
    }

    public String getPair() {
        return pair;
    }

    public LocalDate getCheckedOn() {
        return checkedOn;
    }
}
