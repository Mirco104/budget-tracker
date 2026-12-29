package io.github.mirco104.budget.wealth;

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

/** R56: an asset (a security or crypto); it belongs to no depot, its positions come from its trades (decision 127). */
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

    /** Decision 141: null when the user does not know it. */
    private Integer sri;

    @Column(name = "kid_sri")
    private Integer kidSri;

    @Enumerated(EnumType.STRING)
    @Column(name = "sri_source", nullable = false, length = 3)
    private SriSource sriSource;

    @Enumerated(EnumType.STRING)
    @Column(name = "price_mode", nullable = false, length = 6)
    private PriceMode priceMode;

    @Column(name = "source_key", length = 120)
    private String sourceKey;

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
    public void update(String name, AssetClass assetClass, Integer sri, Integer kidSri, SriSource sriSource,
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

    public Integer getSri() {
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


    public boolean isArchived() {
        return archived;
    }
}
