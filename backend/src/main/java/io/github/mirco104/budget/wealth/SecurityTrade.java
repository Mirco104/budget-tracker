package io.github.mirco104.budget.wealth;

import io.github.mirco104.budget.bankaccount.BankAccount;
import io.github.mirco104.budget.transaction.Transaction;
import io.github.mirco104.budget.user.User;
import io.github.mirco104.budget.wealth.Holdings.TradeKind;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/** R57: a trade of an asset; the opening holding has no money side. */
@Entity
@Table(name = "security_trades")
public class SecurityTrade {

    /** So many decimals that units × price is the paid amount, also for a coin of far less than a cent. */
    static final int PRICE_SCALE = 12;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "owner_id", nullable = false)
    private User owner;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "asset_id", nullable = false)
    private Asset asset;

    @Column(name = "trade_date", nullable = false)
    private LocalDate date;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 7)
    private TradeKind kind;

    @Column(nullable = false, precision = 19, scale = 8)
    private BigDecimal units;

    @Column(nullable = false, precision = 25, scale = PRICE_SCALE)
    private BigDecimal price;

    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal amount;

    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal fee = BigDecimal.ZERO;

    // Decision 127: the depot of the trade; a position is asset x depot
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "depot_account_id", nullable = false)
    private BankAccount depot;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "transaction_id")
    private Transaction transaction;

    // R57: true when the trade created its money side, false when it took a saved booking (R70) or has none
    @Column(name = "money_created", nullable = false)
    private boolean moneyCreated;

    // R79: the run of a savings plan this purchase belongs to; null for any other trade
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "savings_plan_run_id")
    private SavingsPlanRun savingsPlanRun;

    protected SecurityTrade() {
    }

    public SecurityTrade(User owner, Asset asset, BankAccount depot, LocalDate date,
            TradeKind kind, BigDecimal units, BigDecimal price, BigDecimal fee) {
        this.owner = owner;
        this.asset = asset;
        this.depot = depot;
        set(date, kind, units, price, fee);
    }

    /** Whether the price fits into its column: 13 digits before the comma. */
    static boolean priceFits(BigDecimal price) {
        return price.precision() - price.scale() <= 13;
    }

    /** Whether units × price fits into the column of the amount. */
    static boolean amountFits(BigDecimal units, BigDecimal price) {
        return units.multiply(price).setScale(2, RoundingMode.HALF_UP).precision() <= 19;
    }

    /** Sets the values of the trade, also when it is edited. */
    public void set(LocalDate date, TradeKind kind, BigDecimal units, BigDecimal price, BigDecimal fee) {
        this.date = date;
        this.kind = kind;
        this.units = units;
        this.price = price;
        this.fee = fee == null ? BigDecimal.ZERO : fee;
        this.amount = units.multiply(price).setScale(2, RoundingMode.HALF_UP);
    }

    public void setAsset(Asset asset) {
        this.asset = asset;
    }

    public BankAccount getDepot() {
        return depot;
    }

    public void setDepot(BankAccount depot) {
        this.depot = depot;
    }

    /** R43: the days with a holding per depot. */
    public static Map<Long, Set<LocalDate>> holdingDays(List<SecurityTrade> trades) {
        return trades.stream().filter(t -> t.kind == TradeKind.HOLDING)
                .collect(Collectors.groupingBy(t -> t.depot.getId(), Collectors.mapping(t -> t.date, Collectors.toSet())));
    }

    public Holdings.Trade toTrade() {
        return new Holdings.Trade(date, kind, units, price, fee);
    }

    public void setTransaction(Transaction transaction, boolean created) {
        this.transaction = transaction;
        this.moneyCreated = transaction != null && created;
    }

    public SavingsPlanRun getSavingsPlanRun() {
        return savingsPlanRun;
    }

    public void setSavingsPlanRun(SavingsPlanRun savingsPlanRun) {
        this.savingsPlanRun = savingsPlanRun;
    }

    public boolean isMoneyCreated() {
        return moneyCreated;
    }

    public Long getId() {
        return id;
    }

    public Asset getAsset() {
        return asset;
    }

    public LocalDate getDate() {
        return date;
    }

    public TradeKind getKind() {
        return kind;
    }

    public BigDecimal getUnits() {
        return units;
    }

    public BigDecimal getPrice() {
        return price;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public BigDecimal getFee() {
        return fee;
    }

    public Transaction getTransaction() {
        return transaction;
    }
}
