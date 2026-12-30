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
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Collectors;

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

    // The last day of the split, null while it goes on
    @Column(name = "valid_to")
    private LocalDate validTo;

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

    LocalDate getValidTo() {
        return validTo;
    }

    /** Ends the split with the month before (R80); one that ended earlier stays as it is. */
    public void endBefore(YearMonth month) {
        LocalDate last = month.atDay(1).minusDays(1);
        if (validTo == null || validTo.isAfter(last)) {
            validTo = last;
        }
    }

    /** The splits of one item as versions, oldest first. */
    public static List<SavingsPlan.Version> versions(List<SavingsPlanSplit> splits) {
        Map<LocalDate, List<SavingsPlanSplit>> byFrom = splits.stream()
                .collect(Collectors.groupingBy(SavingsPlanSplit::getValidFrom, TreeMap::new, Collectors.toList()));
        return byFrom.entrySet().stream()
                .map(e -> new SavingsPlan.Version(YearMonth.from(e.getKey()),
                        e.getValue().get(0).validTo == null ? null : YearMonth.from(e.getValue().get(0).validTo),
                        e.getValue().stream().map(s -> new SavingsPlan.Share(s.asset.getId(), s.amount)).toList()))
                .toList();
    }

    public Asset getAsset() {
        return asset;
    }

    public BigDecimal getAmount() {
        return amount;
    }
}
