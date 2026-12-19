package io.github.mirco104.budget.wealth;

import io.github.mirco104.budget.bankaccount.BankAccount;
import io.github.mirco104.budget.user.User;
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

/** R56: an asset (a security or crypto) in a depot; its holding comes only from its trades. */
@Entity
@Table(name = "assets")
public class Asset {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "owner_id", nullable = false)
    private User owner;

    @Column(nullable = false, length = 100)
    private String name;

    @Column(length = 12)
    private String isin;

    @Column(length = 20)
    private String symbol;

    @Enumerated(EnumType.STRING)
    @Column(name = "asset_class", nullable = false, length = 20)
    private AssetClass assetClass;

    @Column(nullable = false)
    private int sri;

    @Column(name = "kid_sri")
    private Integer kidSri;

    @Enumerated(EnumType.STRING)
    @Column(name = "sri_source", nullable = false, length = 3)
    private SriSource sriSource;

    @Enumerated(EnumType.STRING)
    @Column(name = "price_mode", nullable = false, length = 6)
    private PriceMode priceMode;

    @Column(name = "source_key", length = 40)
    private String sourceKey;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "depot_account_id", nullable = false)
    private BankAccount depot;

    @Column(nullable = false)
    private boolean archived;

    protected Asset() {
    }

    public Asset(User owner, String isin, String symbol) {
        this.owner = owner;
        this.isin = isin;
        this.symbol = symbol;
    }

    /** Decision 126: ISIN and symbol are optional and can be corrected. */
    public void setCode(String isin, String symbol) {
        this.isin = isin;
        this.symbol = symbol;
    }

    /** R56: name, class, SRI and price mode can change. */
    public void update(String name, AssetClass assetClass, int sri, Integer kidSri, SriSource sriSource,
            PriceMode priceMode) {
        this.name = name;
        this.assetClass = assetClass;
        this.sri = sri;
        this.kidSri = kidSri;
        this.sriSource = sriSource;
        this.priceMode = priceMode;
    }

    public void setSourceKey(String sourceKey) {
        this.sourceKey = sourceKey;
    }

    public void setDepot(BankAccount depot) {
        this.depot = depot;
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

    public String getIsin() {
        return isin;
    }

    public String getSymbol() {
        return symbol;
    }

    public AssetClass getAssetClass() {
        return assetClass;
    }

    public int getSri() {
        return sri;
    }

    public Integer getKidSri() {
        return kidSri;
    }

    public SriSource getSriSource() {
        return sriSource;
    }

    public PriceMode getPriceMode() {
        return priceMode;
    }

    public String getSourceKey() {
        return sourceKey;
    }

    public BankAccount getDepot() {
        return depot;
    }

    public boolean isArchived() {
        return archived;
    }
}
