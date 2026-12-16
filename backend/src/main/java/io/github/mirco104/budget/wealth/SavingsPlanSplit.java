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
import java.util.UUID;

/** R65: the share of one asset in a savings plan from a month on. */
@Entity
@Table(name = "savings_plan_splits")
public class SavingsPlanSplit {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "owner_id", nullable = false)
    private User owner;

    @Column(name = "item_key", nullable = false)
    private UUID itemKey;

    @Column(name = "valid_from", nullable = false)
    private LocalDate validFrom;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "asset_id", nullable = false)
    private Asset asset;

    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal amount;

    protected SavingsPlanSplit() {
    }

    public SavingsPlanSplit(User owner, UUID itemKey, LocalDate validFrom, Asset asset, BigDecimal amount) {
        this.owner = owner;
        this.itemKey = itemKey;
        this.validFrom = validFrom;
        this.asset = asset;
        this.amount = amount;
    }

    public UUID getItemKey() {
        return itemKey;
    }

    public LocalDate getValidFrom() {
        return validFrom;
    }

    public Asset getAsset() {
        return asset;
    }

    public BigDecimal getAmount() {
        return amount;
    }
}
