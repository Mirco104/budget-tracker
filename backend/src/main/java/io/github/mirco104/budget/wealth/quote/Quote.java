package io.github.mirco104.budget.wealth.quote;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import java.io.Serializable;
import java.math.BigDecimal;
import java.time.LocalDate;

/** Section 28.5: a closing price of a quote source; shared by all users, without user data. */
@Entity
@Table(name = "quotes")
@IdClass(Quote.Key.class)
public class Quote {

    public record Key(String sourceKey, LocalDate date) implements Serializable {
        public Key() {
            this(null, null);
        }
    }

    @Id
    @Column(name = "source_key", length = 40)
    private String sourceKey;

    @Id
    @Column(name = "quote_date")
    private LocalDate date;

    @Column(nullable = false, precision = 19, scale = 6)
    private BigDecimal price;

    protected Quote() {
    }

    public Quote(String sourceKey, LocalDate date, BigDecimal price) {
        this.sourceKey = sourceKey;
        this.date = date;
        this.price = price;
    }

    public void setPrice(BigDecimal price) {
        this.price = price;
    }

    public String getSourceKey() {
        return sourceKey;
    }

    public LocalDate getDate() {
        return date;
    }

    public BigDecimal getPrice() {
        return price;
    }
}
