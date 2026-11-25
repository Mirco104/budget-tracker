package io.github.mirco104.budget.device;

import static org.assertj.core.api.Assertions.assertThat;

import java.security.SecureRandom;
import org.junit.jupiter.api.Test;

class RememberTokenTest {

    private final SecureRandom random = new SecureRandom();

    @Test
    void newTokenHasSelectorAndValidatorOf32RandomBytes() {
        RememberToken token = RememberToken.generate(random);

        // 32 bytes are 43 characters in base64url without padding
        assertThat(token.selector()).hasSize(43).matches("[A-Za-z0-9_-]+");
        assertThat(token.validator()).hasSize(43).matches("[A-Za-z0-9_-]+");
        assertThat(token.selector()).isNotEqualTo(token.validator());
        assertThat(RememberToken.generate(random).selector()).isNotEqualTo(token.selector());
    }

    @Test
    void cookieValueParsesBack() {
        RememberToken token = RememberToken.generate(random);

        assertThat(RememberToken.parse(token.cookieValue())).contains(token);
    }

    @Test
    void malformedCookieValuesAreEmpty() {
        assertThat(RememberToken.parse(null)).isEmpty();
        assertThat(RememberToken.parse("")).isEmpty();
        assertThat(RememberToken.parse("no-colon")).isEmpty();
        assertThat(RememberToken.parse(":validator")).isEmpty();
        assertThat(RememberToken.parse("selector:")).isEmpty();
        assertThat(RememberToken.parse("a:b:c")).isEmpty();
        assertThat(RememberToken.parse("sel ector:val")).isEmpty();
        assertThat(RememberToken.parse("x".repeat(101) + ":y")).isEmpty();
    }

    @Test
    void hashIsSha256InBase64UrlAndMatchesOnlyTheSameValidator() {
        RememberToken token = RememberToken.generate(random);
        String hash = RememberToken.hash(token.validator());

        assertThat(hash).hasSize(43).isNotEqualTo(token.validator());
        assertThat(RememberToken.matches(token.validator(), hash)).isTrue();
        assertThat(RememberToken.matches(RememberToken.generate(random).validator(), hash)).isFalse();
        assertThat(RememberToken.matches(token.validator(), null)).isFalse();
    }

    @Test
    void knownHash() {
        // SHA-256 of "abc", base64url without padding
        assertThat(RememberToken.hash("abc")).isEqualTo("ungWv48Bz-pBQUDeXa4iI7ADYaOWF3qctBD_YfIAFa0");
    }
}
