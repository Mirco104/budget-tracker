package io.github.mirco104.budget.wealth.identifier;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;

/** R108: the limit of a free service within a sliding window. */
class RequestLimitTest {

    @Test
    void allowsTheNextQuestionWhenTheFirstIsOutOfTheWindow() {
        RequestLimit limit = new RequestLimit(Duration.ofMinutes(1));
        Instant start = Instant.parse("2026-12-30T10:00:00Z");

        assertThat(limit.take(start, 2)).isTrue();
        assertThat(limit.take(start.plusSeconds(30), 2)).isTrue();
        assertThat(limit.take(start.plusSeconds(59), 2)).isFalse();
        assertThat(limit.take(start.plusSeconds(60), 2)).isTrue();
        assertThat(limit.take(start.plusSeconds(61), 2)).isFalse();
    }

    @Test
    void sharesTheCountBetweenKindsWithTheirOwnMaximum() {
        RequestLimit limit = new RequestLimit(Duration.ofMinutes(1));
        Instant now = Instant.parse("2026-12-30T10:00:00Z");

        assertThat(limit.take(now, 3)).isTrue();
        assertThat(limit.take(now, 3)).isTrue();
        assertThat(limit.take(now, 2)).isFalse();
        assertThat(limit.take(now, 3)).isTrue();
    }
}
