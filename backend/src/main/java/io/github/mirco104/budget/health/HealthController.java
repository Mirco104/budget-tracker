package io.github.mirco104.budget.health;

import java.util.Arrays;
import java.util.List;

import org.springframework.core.env.Environment;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/health")
public class HealthController {

    /** The local profiles of decision 35; only these are named, other profiles (production, tests) give no mode. */
    static final List<String> LOCAL_PROFILES = List.of("dev", "sample");

    /** The test environment on the server (decision 114) sets APP_MODE=test; no Spring profile, "test" is the JUnit one. */
    static final String TEST_ENVIRONMENT = "test";

    /**
     * {@code mode} names a database that is not the real one (ticket #82, #227): a local profile or the test
     * environment; null in production.
     */
    public record HealthResponse(String status, String mode) {
    }

    private final Environment environment;

    public HealthController(Environment environment) {
        this.environment = environment;
    }

    @GetMapping
    public HealthResponse health() {
        return new HealthResponse("UP", mode(environment));
    }

    /**
     * The active local profile (without an active profile the default one, dev, decision 35), otherwise "test" when
     * {@code app.mode} says so; any other value of {@code app.mode} gives no mode.
     */
    static String mode(Environment environment) {
        String[] active = environment.getActiveProfiles();
        String[] profiles = active.length > 0 ? active : environment.getDefaultProfiles();
        return Arrays.stream(profiles).filter(LOCAL_PROFILES::contains).findFirst()
                .orElse(TEST_ENVIRONMENT.equals(environment.getProperty("app.mode", "").trim()) ? TEST_ENVIRONMENT : null);
    }
}
