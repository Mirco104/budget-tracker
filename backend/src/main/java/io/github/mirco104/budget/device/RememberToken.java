package io.github.mirco104.budget.device;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * The value of the remember cookie (decision 102): a selector that finds the row and a validator that proves the
 * device. Only the SHA-256 hash of the validator is stored, so a database dump signs nobody in.
 */
public record RememberToken(String selector, String validator) {

    private static final int BYTES = 32;
    private static final int MAX_PART_LENGTH = 100;
    private static final Pattern PART = Pattern.compile("[A-Za-z0-9_-]+");

    public static RememberToken generate(SecureRandom random) {
        return new RememberToken(randomPart(random), randomPart(random));
    }

    /** Empty for anything that is not {@code selector:validator} in base64url. */
    public static Optional<RememberToken> parse(String cookieValue) {
        if (cookieValue == null) {
            return Optional.empty();
        }
        String[] parts = cookieValue.split(":", -1);
        if (parts.length != 2 || !valid(parts[0]) || !valid(parts[1])) {
            return Optional.empty();
        }
        return Optional.of(new RememberToken(parts[0], parts[1]));
    }

    public static String hash(String validator) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(validator.getBytes(StandardCharsets.UTF_8));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is missing", e);
        }
    }

    /** Compares in constant time, so the answer time tells nothing about the stored hash. */
    public static boolean matches(String validator, String storedHash) {
        if (storedHash == null) {
            return false;
        }
        return MessageDigest.isEqual(
                hash(validator).getBytes(StandardCharsets.US_ASCII), storedHash.getBytes(StandardCharsets.US_ASCII));
    }

    public String cookieValue() {
        return selector + ":" + validator;
    }

    // Keeps the validator out of logs
    @Override
    public String toString() {
        return "RememberToken[" + selector + "]";
    }

    private static boolean valid(String part) {
        return !part.isEmpty() && part.length() <= MAX_PART_LENGTH && PART.matcher(part).matches();
    }

    private static String randomPart(SecureRandom random) {
        byte[] bytes = new byte[BYTES];
        random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}
