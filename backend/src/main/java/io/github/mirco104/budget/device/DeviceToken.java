package io.github.mirco104.budget.device;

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
import java.time.Duration;
import java.time.Instant;

/**
 * A device that stays signed in (US45, decision 102). Holds only hashes of the validator; the cookie of the device holds
 * the validator itself.
 */
@Entity
@Table(name = "device_tokens")
public class DeviceToken {

    /** Valid 14 days after the last use ... */
    static final Duration IDLE = Duration.ofDays(14);
    /** ... and at most 30 days after the sign-in. */
    static final Duration MAX_AGE = Duration.ofDays(30);
    /** The previous validator still counts this long after a rotation (parallel calls while the page loads). */
    static final Duration GRACE = Duration.ofSeconds(60);

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User owner;

    @Column(nullable = false, unique = true, length = 100)
    private String selector;

    @Column(nullable = false, length = 100)
    private String validatorHash;

    @Column(length = 100)
    private String previousValidatorHash;

    private Instant rotatedAt;

    @Column(nullable = false, length = 100)
    private String label;

    @Column(nullable = false)
    private Instant createdAt;

    @Column(nullable = false)
    private Instant lastUsedAt;

    protected DeviceToken() {
    }

    public DeviceToken(User owner, String selector, String validatorHash, String label, Instant now) {
        this.owner = owner;
        this.selector = selector;
        this.validatorHash = validatorHash;
        this.label = label;
        this.createdAt = now;
        this.lastUsedAt = now;
    }

    public Instant expiresAt() {
        Instant idle = lastUsedAt.plus(IDLE);
        Instant max = createdAt.plus(MAX_AGE);
        return idle.isBefore(max) ? idle : max;
    }

    public boolean isExpired(Instant now) {
        return !now.isBefore(expiresAt());
    }

    /** What the validator of a device says about this token. */
    public Check check(String validator, Instant now) {
        if (RememberToken.matches(validator, validatorHash)) {
            return Check.CURRENT;
        }
        if (rotatedAt != null && now.isBefore(rotatedAt.plus(GRACE))
                && RememberToken.matches(validator, previousValidatorHash)) {
            return Check.PREVIOUS;
        }
        return Check.WRONG;
    }

    /** A new validator on every use; the old one stays valid for {@link #GRACE}. */
    public void rotate(String newValidatorHash, Instant now) {
        this.previousValidatorHash = validatorHash;
        this.validatorHash = newValidatorHash;
        this.rotatedAt = now;
        this.lastUsedAt = now;
    }

    public enum Check {
        CURRENT, PREVIOUS, WRONG
    }

    public Long getId() {
        return id;
    }

    public User getOwner() {
        return owner;
    }

    public String getLabel() {
        return label;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getLastUsedAt() {
        return lastUsedAt;
    }
}
