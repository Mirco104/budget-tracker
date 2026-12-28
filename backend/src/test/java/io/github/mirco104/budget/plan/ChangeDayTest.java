package io.github.mirco104.budget.plan;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import io.github.mirco104.budget.TestUsers;
import io.github.mirco104.budget.category.CategoryRepository;
import io.github.mirco104.budget.user.User;
import io.github.mirco104.budget.user.UserService;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

/** P14: changing the day or rhythm of a planned item never gives a month a second term. Today is 2026-12-28. */
@SpringBootTest
@Transactional
class ChangeDayTest {

    @TestConfiguration
    static class FixedClock {
        @Bean
        @Primary
        Clock testClock() {
            return Clock.fixed(LocalDate.of(2026, 12, 28).atStartOfDay(ZoneId.of("Europe/Berlin")).toInstant(),
                    ZoneId.of("Europe/Berlin"));
        }
    }

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private UserService userService;

    @Autowired
    private CategoryRepository categoryRepository;

    private MockMvc mockMvc;
    private User user;

    @BeforeEach
    void signIn() {
        user = TestUsers.create(userService, "person-day@example.test");
        mockMvc = TestUsers.mockMvcFor(context, user);
    }

    @Test
    void aMonthlyAutomaticItemIsNotBookedTwiceWhenItsDayChangesInItsFirstMonth() throws Exception {
        long id = create("AUTO", "MONTH", "2026-12-01", "2026-12");
        assertThat(bookings()).containsExactly("2026-12-01");

        assertThat(preview(id, "AUTO", "MONTH", "2026-12-28", "2026-12")).isEqualTo("0 from 2027-01");
        assertThat(change(id, "AUTO", "MONTH", "2026-12-28", "2026-12")).isEqualTo("2027-01");

        assertThat(bookings()).containsExactly("2026-12-01");
        assertThat(terms("2027-01")).containsExactly("2027-01-28 EXPECTED");
    }

    @Test
    void aMonthlyAutomaticItemIsNotBookedTwiceWhenItsDayChangesInALaterMonth() throws Exception {
        long id = create("AUTO", "MONTH", "2026-10-01", "2026-10");
        assertThat(bookings()).containsExactly("2026-12-01", "2026-11-01", "2026-10-01");

        change(id, "AUTO", "MONTH", "2026-12-28", "2026-12");

        assertThat(bookings()).containsExactly("2026-12-01", "2026-11-01", "2026-10-01");
    }

    @Test
    void aWeeklyAutomaticItemIsNotBookedTwiceWhenItsDayChanges() throws Exception {
        long id = create("AUTO", "WEEK", "2026-12-07", "2026-12");
        assertThat(bookings()).containsExactly("2026-12-28", "2026-12-21", "2026-12-14", "2026-12-07");

        change(id, "AUTO", "WEEK", "2026-12-03", "2026-12");

        assertThat(bookings()).containsExactly("2026-12-28", "2026-12-21", "2026-12-14", "2026-12-07");
    }

    @Test
    void aSkippedTermStaysSkippedWhenTheDayChanges() throws Exception {
        long id = create("TICK", "MONTH", "2026-12-05", "2026-12");
        term("skip", id, "2026-12-05");

        change(id, "TICK", "MONTH", "2026-12-30", "2026-12");

        assertThat(terms("2026-12")).containsExactly("2026-12-05 SKIPPED");
    }

    @Test
    void aTermPaidEarlyStaysPaidWhenTheDayChanges() throws Exception {
        long id = create("TICK", "MONTH", "2026-12-30", "2026-12");
        term("paid", id, "2026-12-30");

        change(id, "TICK", "MONTH", "2026-12-15", "2026-12");

        assertThat(terms("2026-12")).containsExactly("2026-12-30 FULFILLED");
    }

    @Test
    void aWeeklyItemPaidByHandKeepsTheTermsOfTheMonth() throws Exception {
        long id = create("MANUAL", "WEEK", "2026-12-07", "2026-12");
        // Not linked: the booking fulfils the term by its text (P5)
        mockMvc.perform(post("/api/transactions").contentType(MediaType.APPLICATION_JSON).content("""
                        {"amount": -250, "description": "Miete", "date": "2026-12-07", "categoryId": %d}"""
                        .formatted(category()))).andExpect(status().isCreated());

        assertThat(change(id, "MANUAL", "WEEK", "2026-12-03", "2026-12")).isEqualTo("2027-01");

        assertThat(terms("2026-12")).containsExactly("2026-12-07 FULFILLED", "2026-12-14 MISSED", "2026-12-21 MISSED",
                "2026-12-28 EXPECTED");
        assertThat(terms("2027-01")).first().isEqualTo("2027-01-07 EXPECTED");
    }

    @Test
    void anotherAmountAppliesAtOnceInAMonthWithABooking() throws Exception {
        long id = create("AUTO", "MONTH", "2026-10-01", "2026-10");
        bookings();

        // The dialog counts the same day from the month "Gilt ab"
        assertThat(preview(id, "AUTO", "MONTH", "2026-12-01", "2026-12")).isEqualTo("0 from 2026-12");
        assertThat(change(id, "AUTO", "MONTH", "2026-12-01", "2026-12")).isEqualTo("2026-12");

        assertThat(bookings()).containsExactly("2026-12-01", "2026-11-01", "2026-10-01");
    }

    @Test
    void aWrongDayWithoutADoneTermIsCorrectedAtOnce() throws Exception {
        long id = create("TICK", "MONTH", "2026-12-01", "2026-12");

        assertThat(change(id, "TICK", "MONTH", "2026-12-15", "2026-12")).isEqualTo("2026-12");

        assertThat(terms("2026-12")).containsExactly("2026-12-15 MISSED");
    }

    @Test
    void anEarlierStartOnTheSameDayStillAppliesFromThere() throws Exception {
        long id = create("AUTO", "MONTH", "2026-12-01", "2026-12");
        bookings();

        assertThat(preview(id, "AUTO", "MONTH", "2026-10-01", "2026-10")).isEqualTo("2 from 2026-10");
        assertThat(change(id, "AUTO", "MONTH", "2026-10-01", "2026-10")).isEqualTo("2026-10");

        assertThat(bookings()).containsExactly("2026-12-01", "2026-11-01", "2026-10-01");
    }

    @Test
    void aSecondChangeInTheSameMonthPointsToTheNewVersion() throws Exception {
        long id = create("AUTO", "MONTH", "2026-12-01", "2026-12");
        bookings();
        change(id, "AUTO", "MONTH", "2026-12-28", "2026-12");

        mockMvc.perform(put("/api/planned-items/{id}", id).contentType(MediaType.APPLICATION_JSON)
                        .content(body("AUTO", "MONTH", "2026-12-15", "2026-12")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("validFrom"))
                .andExpect(jsonPath("$.errors[0].message")
                        .value("Ab Januar 2027 gilt schon ein neuer Stand. Ändere den Posten dort."));
        assertThat(terms("2027-01")).containsExactly("2027-01-28 EXPECTED");
    }

    @Test
    void anotherUsersItemHasNoPreview() throws Exception {
        long id = create("AUTO", "MONTH", "2026-12-01", "2026-12");
        MockMvc other = TestUsers.mockMvcFor(context, TestUsers.create(userService, "person-night@example.test"));

        other.perform(post("/api/planned-items/past-terms").param("itemId", String.valueOf(id))
                        .contentType(MediaType.APPLICATION_JSON).content(body("AUTO", "MONTH", "2026-12-28", "2026-12")))
                .andExpect(status().isNotFound());
    }

    private long category() {
        return categoryRepository.findAllByOwner(user).stream()
                .filter(c -> c.getName().equals("Wohnen")).findFirst().orElseThrow().getId();
    }

    private String body(String mode, String unit, String anchor, String from) {
        return """
                {"name": "Miete", "amount": -250, "categoryId": %d, "rhythmUnit": "%s", "rhythmCount": 1,
                 "anchorDate": "%s", "entryMode": "%s", "validFrom": "%s"}"""
                .formatted(category(), unit, anchor, mode, from);
    }

    private long create(String mode, String unit, String anchor, String from) throws Exception {
        String json = mockMvc.perform(post("/api/planned-items").contentType(MediaType.APPLICATION_JSON)
                        .content(body(mode, unit, anchor, from)))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(json, "$.id")).longValue();
    }

    /** Changes the item and returns the month from which the change applies. */
    private String change(long id, String mode, String unit, String anchor, String from) throws Exception {
        return JsonPath.read(mockMvc.perform(put("/api/planned-items/{id}", id).contentType(MediaType.APPLICATION_JSON)
                        .content(body(mode, unit, anchor, from)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(), "$.validFrom");
    }

    private String preview(long id, String mode, String unit, String anchor, String from) throws Exception {
        String json = mockMvc.perform(post("/api/planned-items/past-terms").param("itemId", String.valueOf(id))
                        .contentType(MediaType.APPLICATION_JSON).content(body(mode, unit, anchor, from)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(json, "$.count") + " from " + JsonPath.read(json, "$.validFrom");
    }

    private void term(String action, long id, String date) throws Exception {
        mockMvc.perform(post("/api/terms/" + action).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"itemId\": %d, \"date\": \"%s\"}".formatted(id, date)))
                .andExpect(status().is2xxSuccessful());
    }

    /** Dates of all bookings up to the end of 2026, newest first; reading enters the due terms (P6). */
    private List<String> bookings() throws Exception {
        return JsonPath.read(mockMvc.perform(get("/api/transactions").param("from", "2026-01-01").param("to", "2026-12-31"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(), "$[*].date");
    }

    private List<String> terms(String month) throws Exception {
        String json = mockMvc.perform(get("/api/terms").param("from", month + "-01").param("to", month + "-31"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        List<String> dates = JsonPath.read(json, "$[*].date");
        List<String> statuses = JsonPath.read(json, "$[*].status");
        return java.util.stream.IntStream.range(0, dates.size())
                .mapToObj(i -> dates.get(i) + " " + statuses.get(i)).toList();
    }
}
