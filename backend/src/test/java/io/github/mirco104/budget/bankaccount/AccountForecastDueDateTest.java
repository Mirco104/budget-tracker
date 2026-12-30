package io.github.mirco104.budget.bankaccount;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

/**
 * R100, R101, R103: a term belongs to the month of its due date (P5). In 2027 the 31 January and the 28 February are
 * Sundays; today is 10 February.
 */
@SpringBootTest
@Transactional
class AccountForecastDueDateTest {

    @TestConfiguration
    static class FixedClock {
        @Bean
        @Primary
        Clock testClock() {
            return Clock.fixed(LocalDate.of(2027, 2, 10).atStartOfDay(ZoneId.of("Europe/Berlin")).toInstant(),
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
    private long giro;
    private long tagesgeld;

    @BeforeEach
    void signIn() throws Exception {
        user = TestUsers.create(userService, "person-w@example.test");
        mockMvc = TestUsers.mockMvcFor(context, user);
        giro = number(mockMvc.perform(get("/api/bank-accounts")), "$[0].id");
        tagesgeld = number(send("/api/bank-accounts", "{\"name\": \"Tagesgeld\", \"role\": \"SAVINGS\"}"), "$.id");
    }

    @Test
    void aTermMovedIntoTheMonthIsPlannedInItAndCanBeTickedOff() throws Exception {
        long rent = item("Miete", 620, "Wohnen", 1, "2027-01-31");
        balance(giro, 500);

        // The Übersicht and the list of the month show the same term (R104)
        mockMvc.perform(get("/api/dashboard").param("month", "2027-02")).andExpect(jsonPath("$.expected.count").value(1));
        mockMvc.perform(get("/api/terms").param("from", "2027-02-01").param("to", "2027-02-28"))
                .andExpect(jsonPath("$[*].date").value(contains("2027-01-31")));
        // 28 February is due on 1 March, so neither the end of the month nor the shortage knows it
        forecast().andExpect(jsonPath("$.accounts[0].forecast.outgoing.terms", hasSize(1)))
                .andExpect(jsonPath("$.accounts[0].forecast.outgoing.terms[0].date").value("2027-01-31"))
                .andExpect(jsonPath("$.accounts[0].forecast.outgoing.terms[0].dueDate").value("2027-02-01"))
                .andExpect(jsonPath("$.accounts[0].forecast.monthEnd").value(-120.0))
                .andExpect(jsonPath("$.accounts[0].forecast.shortage.from").value("2027-02-10"))
                .andExpect(jsonPath("$.accounts[0].forecast.shortage.lowest").value(-120.0));

        send("/api/terms/paid", "{\"itemId\": %d, \"date\": \"2027-01-31\"}".formatted(rent))
                .andExpect(status().is2xxSuccessful());
        forecast().andExpect(jsonPath("$.accounts[0].forecast.outgoing.terms", hasSize(0)))
                .andExpect(jsonPath("$.accounts[0].forecast.shortage").isEmpty());
        mockMvc.perform(get("/api/notifications")).andExpect(jsonPath("$[?(@.kind == 'LOWER_LIMIT')]", hasSize(0)));
    }

    @Test
    void aGoalGetsTheRatesDueInTheMonth() throws Exception {
        balance(giro, 1000);
        balance(tagesgeld, 1000);
        long goal = number(send("/api/saving-goals", "{\"name\": \"Auto\", \"accountId\": %d, \"reserved\": 100}"
                .formatted(tagesgeld)).andExpect(status().isCreated()), "$.id");
        send("/api/planned-items", """
                {"name": "Sparen", "amount": 150, "saving": true, "accountId": %d, "targetAccountId": %d, "savingGoalId": %d,
                 "rhythmUnit": "MONTH", "rhythmCount": 1, "anchorDate": "2027-01-31", "workdaysOnly": true,
                 "entryMode": "TICK", "validFrom": "2027-01"}""".formatted(giro, tagesgeld, goal)).andExpect(status().isCreated());

        forecast().andExpect(jsonPath("$.accounts[1].forecast.incoming.amount").value(150.0))
                .andExpect(jsonPath("$.accounts[1].forecast.incoming.terms[0].dueDate").value("2027-02-01"))
                .andExpect(jsonPath("$.accounts[1].goals[0].amount").value(250.0));
    }

    @Test
    void aReserveKeepsWhatItPaysOnlyNextMonth() throws Exception {
        item("Kfz-Versicherung", 300, "Mobilität", 3, "2027-02-28");
        balance(giro, 1000);

        // Two monthly shares; the payment of 28 February leaves the account on 1 March
        forecast().andExpect(jsonPath("$.accounts[0].forecast.outgoing.terms", hasSize(0)))
                .andExpect(jsonPath("$.accounts[0].forecast.reserves.list[0].amount").value(200.0))
                .andExpect(jsonPath("$.accounts[0].forecast.reserves.list[0].nextDue").value("2027-03-01"));
    }

    private long item(String name, int amount, String category, int months, String anchor) throws Exception {
        return number(send("/api/planned-items", """
                {"name": "%s", "amount": -%d, "categoryId": %d, "rhythmUnit": "MONTH", "rhythmCount": %d,
                 "anchorDate": "%s", "workdaysOnly": true, "entryMode": "TICK", "validFrom": "2027-01"}"""
                .formatted(name, amount, category(category), months, anchor)).andExpect(status().isCreated()), "$.id");
    }

    private void balance(long account, int amount) throws Exception {
        send("/api/bank-accounts/" + account + "/balances", "{\"date\": \"2027-02-10\", \"amount\": %d}".formatted(amount))
                .andExpect(status().is2xxSuccessful());
    }

    private ResultActions forecast() throws Exception {
        return mockMvc.perform(get("/api/accounts/forecast")).andExpect(status().isOk());
    }

    private ResultActions send(String url, String body) throws Exception {
        return mockMvc.perform(post(url).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private long category(String name) {
        return categoryRepository.findAllByOwner(user).stream().filter(c -> c.getName().equals(name))
                .findFirst().orElseThrow().getId();
    }

    private static long number(ResultActions result, String path) throws Exception {
        return ((Number) JsonPath.read(result.andReturn().getResponse().getContentAsString(), path)).longValue();
    }
}
