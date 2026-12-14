package io.github.mirco104.budget.reserve;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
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

/** R52, R53: the automatic rates into a reserve and the modes of a rare item. */
@SpringBootTest
@Transactional
class ReserveRatesSyncTest {

    /** Today is 2026-12-14; the item applies from October, so October to December get a rate. */
    @TestConfiguration
    static class FixedClock {
        @Bean
        @Primary
        Clock testClock() {
            return Clock.fixed(LocalDate.of(2026, 12, 14).atStartOfDay(ZoneId.of("Europe/Berlin")).toInstant(),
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
    private long itemId;

    @BeforeEach
    void signIn() throws Exception {
        User user = TestUsers.create(userService, "person-h@example.test");
        mockMvc = TestUsers.mockMvcFor(context, user);
        long mobility = categoryRepository.findAllByOwner(user).stream()
                .filter(c -> c.getName().equals("Mobilität")).findFirst().orElseThrow().getId();
        String json = mockMvc.perform(post("/api/planned-items").contentType(MediaType.APPLICATION_JSON).content("""
                        {"name": "Kfz-Versicherung", "amount": -600, "categoryId": %d, "rhythmUnit": "MONTH",
                         "rhythmCount": 12, "anchorDate": "2027-03-01", "entryMode": "MANUAL", "validFrom": "2026-10"}"""
                        .formatted(mobility)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.reserveMode").value("IN_APP"))
                .andReturn().getResponse().getContentAsString();
        itemId = ((Number) JsonPath.read(json, "$.id")).longValue();
    }

    @Test
    void ratesAreBookedEachMonthAndADeletedOneStaysDeleted() throws Exception {
        mockMvc.perform(get("/api/dashboard").param("month", "2026-12"))
                .andExpect(jsonPath("$.reserves[0].monthly").value(50.0))
                .andExpect(jsonPath("$.reserves[0].balance").value(150.0))
                // The rate is Sparen into a pot and counts as Ist in the budget row (R54)
                .andExpect(jsonPath("$.saving.pots").value(50.0))
                .andExpect(jsonPath("$.categories[?(@.name == 'Mobilität')].actual").value(50.0));
        String list = mockMvc.perform(get("/api/transactions").param("month", "2026-11"))
                .andExpect(jsonPath("$[?(@.auto == true && @.amount == -50.0)].description").value("Rücklage Kfz-Versicherung"))
                .andReturn().getResponse().getContentAsString();
        List<Number> ids = JsonPath.read(list, "$[?(@.amount == -50.0)].id");

        mockMvc.perform(delete("/api/transactions/{id}", ids.get(0).longValue())).andExpect(status().isNoContent());
        mockMvc.perform(get("/api/dashboard").param("month", "2026-12"))
                .andExpect(jsonPath("$.reserves[0].balance").value(100.0));
        mockMvc.perform(get("/api/transactions").param("month", "2026-11"))
                .andExpect(jsonPath("$[?(@.amount == -50.0)]").isEmpty());
    }

    // R53: a saved expense can be linked to the term it is; the reserve then pays it silently
    @Test
    void aSavedExpenseLinkedToTheTermIsPaidFromTheReserve() throws Exception {
        String json = mockMvc.perform(post("/api/transactions").contentType(MediaType.APPLICATION_JSON).content("""
                        {"amount": -100, "description": "Werkstatt", "date": "2026-12-10"}"""))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        long id = ((Number) JsonPath.read(json, "$.id")).longValue();
        mockMvc.perform(put("/api/planned-items/{id}", itemId).contentType(MediaType.APPLICATION_JSON).content("""
                        {"name": "Kfz-Versicherung", "amount": -600, "rhythmUnit": "MONTH", "rhythmCount": 12,
                         "anchorDate": "2026-12-10", "entryMode": "MANUAL", "validFrom": "2026-10",
                         "categoryId": %d}""".formatted(mobility())))
                .andExpect(status().isOk());

        mockMvc.perform(put("/api/transactions/{id}", id).contentType(MediaType.APPLICATION_JSON).content("""
                        {"amount": -100, "description": "Werkstatt", "date": "2026-12-10", "categoryId": %d,
                         "replaces": {"itemId": %d, "date": "2026-12-10"}}""".formatted(mobility(), itemId)))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/dashboard").param("month", "2026-12"))
                .andExpect(jsonPath("$.reserves[0].fromPot").value(100.0))
                .andExpect(jsonPath("$.reserves[0].shortfall").value(0.0));
    }

    private long mobility() {
        return categoryRepository.findAll().stream().filter(c -> c.getName().equals("Mobilität"))
                .map(c -> c.getId()).max(Long::compare).orElseThrow();
    }

    @Test
    void theModesOfTheItem() throws Exception {
        // ACCOUNT needs an account
        mockMvc.perform(put("/api/planned-items/{id}/reserve-account", itemId).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"mode\": \"ACCOUNT\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("accountId"));
        // NONE: no reserve and no rates; the item counts nothing before its payment
        mockMvc.perform(put("/api/planned-items/{id}/reserve-account", itemId).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"mode\": \"NONE\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reserveMode").value("NONE"));
        mockMvc.perform(get("/api/dashboard").param("month", "2026-12"))
                .andExpect(jsonPath("$.reserves").isEmpty())
                .andExpect(jsonPath("$.saving.actual").value(0.0));
    }
}
