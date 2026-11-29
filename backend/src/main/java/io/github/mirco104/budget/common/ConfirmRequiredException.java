package io.github.mirco104.budget.common;

/** 403 with code confirm-required: the session came from a device token and must be confirmed first (US45). */
public class ConfirmRequiredException extends RuntimeException {

    public static final String CODE = "confirm-required";

    public ConfirmRequiredException() {
        super("Bitte bestätige, dass du es bist.");
    }
}
