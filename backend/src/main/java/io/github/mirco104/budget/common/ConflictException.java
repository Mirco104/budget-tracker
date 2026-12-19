package io.github.mirco104.budget.common;

/**
 * 409, e.g. a name that is already taken or a resource that is still in use. existingId names the resource that is
 * already there (e.g. the asset with the same ISIN, decision 127); it goes into the problem as "existingId".
 */
public class ConflictException extends RuntimeException {

    private final Long existingId;

    public ConflictException(String message) {
        this(message, null);
    }

    public ConflictException(String message, Long existingId) {
        super(message);
        this.existingId = existingId;
    }

    public Long getExistingId() {
        return existingId;
    }
}
