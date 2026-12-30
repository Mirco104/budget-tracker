package io.github.mirco104.budget.wealth;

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

/** R67: the exemption order at a bank for a year, with the value used from the broker. */
@Entity
@Table(name = "exemption_orders")
public class ExemptionOrder {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "owner_id", nullable = false)
    private User owner;

    @Column(name = "tax_year", nullable = false)
    private int year;

    // Decision 130: the bank of the order
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "bank_id", nullable = false)
    private io.github.mirco104.budget.bankaccount.Bank bank;

    @Column(precision = 19, scale = 2)
    private BigDecimal amount;

    @Column(name = "broker_used", precision = 19, scale = 2)
    private BigDecimal brokerUsed;

    @Column(name = "broker_date")
    private LocalDate brokerDate;

    protected ExemptionOrder() {
    }

    public ExemptionOrder(User owner, int year, io.github.mirco104.budget.bankaccount.Bank bank) {
        this.owner = owner;
        this.year = year;
        this.bank = bank;
    }

    int getYear() {
        return year;
    }

    public io.github.mirco104.budget.bankaccount.Bank getBank() {
        return bank;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public BigDecimal getBrokerUsed() {
        return brokerUsed;
    }

    public LocalDate getBrokerDate() {
        return brokerDate;
    }

    public void update(BigDecimal amount, BigDecimal brokerUsed, LocalDate brokerDate) {
        this.amount = amount;
        this.brokerUsed = brokerUsed;
        this.brokerDate = brokerUsed == null ? null : brokerDate;
    }
}
