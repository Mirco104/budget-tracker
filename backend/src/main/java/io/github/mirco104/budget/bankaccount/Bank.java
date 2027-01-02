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

/** Decision 130 (R67): a bank of a user; accounts and exemption orders refer to it. The name is unique per user. */
@Entity
@Table(name = "banks")
public class Bank {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "owner_id", nullable = false)
    private User owner;

    @Column(nullable = false, length = 50)
    private String name;

    // R112: null until the user enters one, then it goes by the name
    @Column(name = "short_name", length = 3)
    private String shortName;

    // R112: 0 to 5, the frontend has the colors
    @Column(nullable = false)
    private int color;

    protected Bank() {
    }

    public Bank(User owner, String name, int color) {
        this.owner = owner;
        this.name = name;
        this.color = color;
    }

    public Long getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getShortName() {
        return shortName == null ? BankMark.shortName(name) : shortName;
    }

    /** An empty one or the one that goes by the name anyway is not kept, so it follows the name. */
    public void setShortName(String shortName) {
        this.shortName = shortName.isEmpty() || shortName.equals(BankMark.shortName(name)) ? null : shortName;
    }

    public int getColor() {
        return color;
    }

    public void setColor(int color) {
        this.color = color;
    }
}
