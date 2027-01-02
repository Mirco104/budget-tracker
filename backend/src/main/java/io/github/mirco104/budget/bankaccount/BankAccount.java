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

/** A bank account of a user (R26). Every transaction and series is booked on one. */
@Entity
@Table(name = "bank_accounts")
public class BankAccount {

    /** Name of the account every user starts with (decision 39). */
    public static final String DEFAULT_NAME = "Girokonto";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // R15: every account belongs to one user
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "owner_id", nullable = false)
    private User owner;

    @Column(nullable = false, length = 50)
    private String name;

    // Normalized by Iban.normalize, null without IBAN
    @Column(length = 34)
    private String iban;

    @Column(name = "default_account", nullable = false)
    private boolean defaultAccount;

    // Concept 3.4: only Alltag counts in income and expenses (P1)
    @jakarta.persistence.Enumerated(jakarta.persistence.EnumType.STRING)
    @Column(nullable = false, length = 8)
    private AccountRole role = AccountRole.EVERYDAY;

    @Column(nullable = false)
    private boolean archived;

    // R67, decision 130: the bank of the account, for the exemption order; null until the user chooses one
    @jakarta.persistence.ManyToOne(fetch = jakarta.persistence.FetchType.LAZY)
    @jakarta.persistence.JoinColumn(name = "bank_id")
    private Bank bank;

    public Bank getBank() {
        return bank;
    }

    /** The name of the bank, null without one. */
    public String getBankName() {
        return bank == null ? null : bank.getName();
    }

    public void setBank(Bank bank) {
        this.bank = bank;
    }

    // R113: null until the user chooses one, then it goes by the kind of the account
    @jakarta.persistence.Enumerated(jakarta.persistence.EnumType.STRING)
    @Column(length = 5)
    private AccountIcon icon;

    public AccountIcon getIcon() {
        return icon;
    }

    public void setIcon(AccountIcon icon) {
        this.icon = icon;
    }

    // P12 (27h, decision 65): below it the balance is orange on Konten and the bell warns; replaces the comfort amount
    @jakarta.persistence.Enumerated(jakarta.persistence.EnumType.STRING)
    @Column(name = "lower_limit_mode", nullable = false, length = 6)
    private LowerLimitMode lowerLimitMode = LowerLimitMode.ZERO;

    @Column(name = "lower_limit", precision = 12, scale = 2)
    private java.math.BigDecimal lowerLimit;

    protected BankAccount() {
    }

    public BankAccount(User owner, String name, String iban, boolean defaultAccount) {
        this.owner = owner;
        this.name = name;
        this.iban = iban;
        this.defaultAccount = defaultAccount;
    }

    public Long getId() {
        return id;
    }

    public User getOwner() {
        return owner;
    }

    public String getName() {
        return name;
    }

    public String getIban() {
        return iban;
    }

    public boolean isDefaultAccount() {
        return defaultAccount;
    }

    public boolean isArchived() {
        return archived;
    }

    public void update(String name, String iban, boolean archived) {
        this.name = name;
        this.iban = iban;
        this.archived = archived;
    }

    public void setDefaultAccount(boolean defaultAccount) {
        this.defaultAccount = defaultAccount;
    }

    public AccountRole getRole() {
        return role;
    }

    public void setRole(AccountRole role) {
        this.role = role;
    }

    public LowerLimitMode getLowerLimitMode() {
        return lowerLimitMode;
    }

    public java.math.BigDecimal getLowerLimit() {
        return lowerLimit;
    }

    /** P12: the amount is kept only for CUSTOM. */
    public void setLowerLimit(LowerLimitMode mode, java.math.BigDecimal amount) {
        this.lowerLimitMode = mode;
        this.lowerLimit = mode == LowerLimitMode.CUSTOM ? amount : null;
    }

    /** P12: the lower limit as an amount, null without one. */
    public java.math.BigDecimal limit() {
        return AccountBalance.limit(lowerLimitMode, lowerLimit);
    }
}
