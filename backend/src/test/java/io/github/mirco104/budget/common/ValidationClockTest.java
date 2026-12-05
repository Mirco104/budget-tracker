package io.github.mirco104.budget.common;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.mirco104.budget.account.ChangeStageRequest;
import jakarta.validation.Validator;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

/** @PastOrPresent checks against the app clock (Europe/Berlin), not the zone of the JVM. */
@SpringBootTest
class ValidationClockTest {

    /** Today is 2031-01-01 in Berlin, a day the system clock has not reached yet. */
    @TestConfiguration
    static class FixedClock {
        @Bean
        @Primary
        Clock testClock() {
            return Clock.fixed(LocalDate.of(2031, 1, 1).atStartOfDay(ZoneId.of("Europe/Berlin")).toInstant(),
                    ZoneId.of("Europe/Berlin"));
        }
    }

    @Autowired
    private Validator validator;

    @Test
    void todayOfTheAppClockIsNotInTheFuture() {
        assertThat(validator.validate(new ChangeStageRequest(2, true, LocalDate.of(2031, 1, 1)))).isEmpty();
    }

    @Test
    void tomorrowOfTheAppClockIsInTheFuture() {
        assertThat(validator.validate(new ChangeStageRequest(2, true, LocalDate.of(2031, 1, 2))))
                .extracting(violation -> violation.getPropertyPath().toString())
                .containsExactly("entriesFrom");
    }
}
