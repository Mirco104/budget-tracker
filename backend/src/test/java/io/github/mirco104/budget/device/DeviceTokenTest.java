package io.github.mirco104.budget.device;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.github.mirco104.budget.TestUsers;
import io.github.mirco104.budget.auth.LoginAttempts;
import io.github.mirco104.budget.user.Role;
import io.github.mirco104.budget.user.User;
import io.github.mirco104.budget.user.UserService;
import jakarta.servlet.http.Cookie;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

/** US45, decision 102: stay signed in on this device, device list, sign-out of devices and confirming again. */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class DeviceTokenTest {

    private static final String EMAIL = "person-b@example.test";
    private static final String OTHER = "person-c@example.test";
    private static final String IP = "127.0.0.1";
    // Tests run over HTTP, so the cookie has no __Host- prefix (decision 102 (3))
    private static final String COOKIE = "remember";

    /** A clock the tests move forward. */
    static class MovableClock extends Clock {
        private Instant now = Instant.parse("2026-11-25T08:00:00Z");

        void advance(Duration duration) {
            now = now.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return ZoneId.of("Europe/Berlin");
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }

    @TestConfiguration
    static class Config {
        @Bean
        @Primary
        MovableClock movableClock() {
            return new MovableClock();
        }
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserService userService;

    @Autowired
    private DeviceTokenRepository tokenRepository;

    @Autowired
    private LoginAttempts loginAttempts;

    @Autowired
    private MovableClock clock;

    private User user;

    @BeforeEach
    void createUsers() {
        user = TestUsers.create(userService, EMAIL);
        TestUsers.create(userService, OTHER);
        releaseTheLocks();
    }

    // The locks live in memory and outlast this class
    @AfterEach
    void releaseTheLocks() {
        loginAttempts.reset(EMAIL);
        loginAttempts.resetIp(IP);
    }

    @Test
    void withoutTheBoxThereIsNoToken() throws Exception {
        MvcResult result = login(new MockHttpSession(), EMAIL, false);

        assertThat(rememberCookie(result)).isNull();
        assertThat(tokenRepository.findAll()).isEmpty();
    }

    @Test
    void withTheBoxTheDeviceGetsAStrictHttpOnlyCookieAndShowsInTheList() throws Exception {
        MockHttpSession session = new MockHttpSession();
        Instant start = clock.instant();
        MvcResult result = login(session, EMAIL, true);

        String header = setCookieHeader(result);
        assertThat(header).contains("HttpOnly", "SameSite=Strict", "Path=/", "Max-Age=" + Duration.ofDays(14).toSeconds());
        // Only the hash is stored, never the validator of the cookie
        String validator = rememberCookie(result).getValue().split(":")[1];
        assertThat(tokenRepository.findAll()).singleElement()
                .satisfies(token -> assertThat(RememberToken.matches(validator, hashOf(token))).isTrue());

        mockMvc.perform(get("/api/account/devices").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].label").value("Chrome · Windows"))
                .andExpect(jsonPath("$[0].current").value(true))
                .andExpect(jsonPath("$[0].expiresAt").value(start.plus(Duration.ofDays(14)).toString()));
    }

    @Test
    void theTokenSignsInAgainAfterARestartAndRotates() throws Exception {
        Cookie first = rememberCookie(login(new MockHttpSession(), EMAIL, true));

        // A new session without sign-in, as after a restart of the server
        MockHttpSession restarted = new MockHttpSession();
        String before = restarted.getId();
        MvcResult result = mockMvc.perform(get("/api/auth/me").session(restarted).cookie(first))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(EMAIL))
                .andReturn();

        assertThat(restarted.getId()).isNotEqualTo(before);
        Cookie second = rememberCookie(result);
        assertThat(second.getValue()).isNotEqualTo(first.getValue());
        assertThat(second.getValue().split(":")[0]).isEqualTo(first.getValue().split(":")[0]);
        mockMvc.perform(get("/api/auth/me").cookie(second)).andExpect(status().isOk());
    }

    @Test
    void theReplacedValueCountsOneMinuteAndThenSignsTheDeviceOut() throws Exception {
        Cookie first = rememberCookie(login(new MockHttpSession(), EMAIL, true));
        Cookie second = rememberCookie(mockMvc.perform(get("/api/auth/me").cookie(first)).andReturn());

        // A parallel call of the same page load
        clock.advance(Duration.ofSeconds(30));
        mockMvc.perform(get("/api/auth/me").cookie(first)).andExpect(status().isOk());

        // Later the old value means a copy: the device is signed out, also for the new value
        clock.advance(Duration.ofSeconds(31));
        mockMvc.perform(get("/api/auth/me").cookie(first)).andExpect(status().isUnauthorized());
        assertThat(tokenRepository.findAll()).isEmpty();
        mockMvc.perform(get("/api/auth/me").cookie(second)).andExpect(status().isUnauthorized());
    }

    @Test
    void theTokenEndsAfter14DaysWithoutUse() throws Exception {
        Cookie cookie = rememberCookie(login(new MockHttpSession(), EMAIL, true));

        clock.advance(Duration.ofDays(14));

        mockMvc.perform(get("/api/auth/me").cookie(cookie)).andExpect(status().isUnauthorized());
        assertThat(tokenRepository.findAll()).isEmpty();
    }

    @Test
    void theTokenEndsAfter30DaysEvenWhenUsed() throws Exception {
        Cookie cookie = rememberCookie(login(new MockHttpSession(), EMAIL, true));
        for (int day = 10; day < 30; day += 10) {
            clock.advance(Duration.ofDays(10));
            cookie = rememberCookie(mockMvc.perform(get("/api/auth/me").cookie(cookie))
                    .andExpect(status().isOk()).andReturn());
        }

        clock.advance(Duration.ofDays(10));

        mockMvc.perform(get("/api/auth/me").cookie(cookie)).andExpect(status().isUnauthorized());
    }

    @Test
    void aSignedOutDeviceEndsItsRunningSessionAtOnce() throws Exception {
        MockHttpSession phone = new MockHttpSession();
        login(phone, EMAIL, true);
        MockHttpSession laptop = new MockHttpSession();
        login(laptop, EMAIL, false);
        long phoneId = tokenRepository.findAll().getFirst().getId();

        mockMvc.perform(delete("/api/account/devices/" + phoneId).session(laptop).with(csrf()))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/auth/me").session(phone)).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/auth/me").session(laptop)).andExpect(status().isOk());
    }

    @Test
    void signingOutEverywhereElseKeepsOnlyThisDevice() throws Exception {
        MockHttpSession phone = new MockHttpSession();
        login(phone, EMAIL, true);
        MockHttpSession laptop = new MockHttpSession();
        login(laptop, EMAIL, false);
        MockHttpSession tablet = new MockHttpSession();
        login(tablet, EMAIL, true);
        clock.advance(Duration.ofSeconds(1));

        mockMvc.perform(post("/api/account/devices/sign-out-others").session(tablet).with(csrf()))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/auth/me").session(phone)).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/auth/me").session(laptop)).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/account/devices").session(tablet))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].current").value(true));
    }

    @Test
    void aNewPasswordSignsOutTheOtherDevices() throws Exception {
        MockHttpSession phone = new MockHttpSession();
        login(phone, EMAIL, true);
        MockHttpSession laptop = new MockHttpSession();
        login(laptop, EMAIL, false);

        mockMvc.perform(put("/api/account/password").session(laptop).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"currentPassword\": \"%s\", \"newPassword\": \"another-test-password\"}"
                                .formatted(TestUsers.PASSWORD)))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/auth/me").session(phone)).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/auth/me").session(laptop)).andExpect(status().isOk());
        assertThat(tokenRepository.findAll()).isEmpty();
    }

    @Test
    void anotherUsersDeviceIsNotFound() throws Exception {
        login(new MockHttpSession(), OTHER, true);
        long otherId = tokenRepository.findAll().getFirst().getId();
        MockHttpSession session = new MockHttpSession();
        login(session, EMAIL, false);

        mockMvc.perform(delete("/api/account/devices/" + otherId).session(session).with(csrf()))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/account/devices").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
        assertThat(tokenRepository.findAll()).hasSize(1);
    }

    @Test
    void signingOutForgetsTheDevice() throws Exception {
        MockHttpSession session = new MockHttpSession();
        Cookie cookie = rememberCookie(login(session, EMAIL, true));

        MvcResult result = mockMvc.perform(post("/api/auth/logout").session(session).with(csrf()).cookie(cookie))
                .andExpect(status().isNoContent()).andReturn();

        assertThat(setCookieHeader(result)).contains("Max-Age=0");
        assertThat(tokenRepository.findAll()).isEmpty();
        mockMvc.perform(get("/api/auth/me").cookie(cookie)).andExpect(status().isUnauthorized());
    }

    @Test
    void aSessionFromTheTokenConfirmsBeforeTheExport() throws Exception {
        Cookie cookie = rememberCookie(login(new MockHttpSession(), EMAIL, true));
        MockHttpSession session = new MockHttpSession();
        mockMvc.perform(get("/api/auth/me").session(session).cookie(cookie)).andExpect(status().isOk());

        mockMvc.perform(get("/api/account/export").session(session))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("confirm-required"))
                .andExpect(jsonPath("$.detail").value("Bitte bestätige, dass du es bist."));
        mockMvc.perform(post("/api/auth/confirm").session(session).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"password\": \"wrong-password-123\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("password"))
                .andExpect(jsonPath("$.errors[0].message").value("Das Passwort ist falsch."));
        mockMvc.perform(post("/api/auth/confirm").session(session).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"password\": \"%s\"}".formatted(TestUsers.PASSWORD)))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/account/export").session(session)).andExpect(status().isOk());
        // The session keeps its device
        mockMvc.perform(get("/api/account/devices").session(session))
                .andExpect(jsonPath("$[0].current").value(true));
    }

    @Test
    void wrongPasswordsWhileConfirmingCountForTheLock() throws Exception {
        Cookie cookie = rememberCookie(login(new MockHttpSession(), EMAIL, true));
        MockHttpSession session = new MockHttpSession();
        mockMvc.perform(get("/api/auth/me").session(session).cookie(cookie)).andExpect(status().isOk());

        for (int i = 0; i < 5; i++) {
            mockMvc.perform(post("/api/auth/confirm").session(session).with(csrf())
                            .contentType(MediaType.APPLICATION_JSON).content("{\"password\": \"wrong-password-123\"}"))
                    .andExpect(status().isBadRequest());
        }

        mockMvc.perform(post("/api/auth/confirm").session(session).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"password\": \"%s\"}".formatted(TestUsers.PASSWORD)))
                .andExpect(status().isTooManyRequests());
    }

    @Test
    void adminActionsFromTheTokenConfirmFirst() throws Exception {
        TestUsers.create(userService, "person-d@example.test", Role.ADMIN);
        Cookie cookie = rememberCookie(login(new MockHttpSession(), "person-d@example.test", true));
        MockHttpSession session = new MockHttpSession();
        mockMvc.perform(get("/api/auth/me").session(session).cookie(cookie)).andExpect(status().isOk());

        mockMvc.perform(post("/api/invitations").session(session).with(csrf()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("confirm-required"));
        mockMvc.perform(post("/api/users/{id}/password-reset", user.getId()).session(session).with(csrf()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("confirm-required"));
        mockMvc.perform(put("/api/users/{id}/role", user.getId()).session(session).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"role\": \"ADMIN\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("confirm-required"));

        mockMvc.perform(post("/api/auth/confirm").session(session).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"password\": \"%s\"}".formatted(TestUsers.PASSWORD)))
                .andExpect(status().isNoContent());
        mockMvc.perform(post("/api/invitations").session(session).with(csrf())).andExpect(status().isCreated());
    }

    @Test
    void aSessionWithThePasswordNeedsNoConfirmation() throws Exception {
        MockHttpSession session = new MockHttpSession();
        login(session, EMAIL, true);

        mockMvc.perform(get("/api/account/export").session(session)).andExpect(status().isOk());
    }

    private MvcResult login(MockHttpSession session, String email, boolean remember) throws Exception {
        return mockMvc.perform(post("/api/auth/login").session(session).with(csrf())
                        .header(HttpHeaders.USER_AGENT, "Mozilla/5.0 (Windows NT 10.0; Win64; x64) "
                                + "AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\": \"%s\", \"password\": \"%s\", \"remember\": %s}"
                                .formatted(email, TestUsers.PASSWORD, remember)))
                .andExpect(status().isNoContent())
                .andReturn();
    }

    // The last remember cookie of the response with a value, or null
    private static Cookie rememberCookie(MvcResult result) {
        Cookie found = null;
        for (String header : result.getResponse().getHeaders(HttpHeaders.SET_COOKIE)) {
            if (header.startsWith(COOKIE + "=") && !header.startsWith(COOKIE + "=;")) {
                found = new Cookie(COOKIE, header.substring(COOKIE.length() + 1, header.indexOf(';')));
            }
        }
        return found;
    }

    private static String setCookieHeader(MvcResult result) {
        List<String> headers = result.getResponse().getHeaders(HttpHeaders.SET_COOKIE).stream()
                .filter(header -> header.startsWith(COOKIE + "=")).toList();
        return headers.getLast();
    }

    private static String hashOf(DeviceToken token) throws Exception {
        java.lang.reflect.Field field = DeviceToken.class.getDeclaredField("validatorHash");
        field.setAccessible(true);
        return (String) field.get(token);
    }
}
