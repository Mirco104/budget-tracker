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

/** R68: a real asset or a debt; its values are dated, and a debt may belong to a real asset. */
@Entity
@Table(name = "wealth_items")
public class WealthItem {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "owner_id", nullable = false)
    private User owner;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 4)
    private WealthItemKind kind;

    @Column(nullable = false, length = 100)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(name = "item_class", nullable = false, length = 20)
    private WealthItemClass itemClass;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "linked_item_id")
    private WealthItem linkedItem;

    @Column(nullable = false)
    private boolean archived;

    protected WealthItem() {
    }

    public WealthItem(User owner, WealthItemKind kind) {
        this.owner = owner;
        this.kind = kind;
    }

    public void update(String name, WealthItemClass itemClass, WealthItem linkedItem) {
        this.name = name;
        this.itemClass = itemClass;
        this.linkedItem = linkedItem;
    }

    public Long getId() {
        return id;
    }

    public WealthItemKind getKind() {
        return kind;
    }

    public String getName() {
        return name;
    }

    public WealthItemClass getItemClass() {
        return itemClass;
    }

    public WealthItem getLinkedItem() {
        return linkedItem;
    }

    public boolean isArchived() {
        return archived;
    }
}
