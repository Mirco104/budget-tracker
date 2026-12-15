package io.github.mirco104.budget.reserve;

import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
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

/** Decision E41: saving goals and reserves on a savings account are taken over into pots once. */
@SpringBootTest
@Transactional
class PotTakeOverTest {

    /** Today is 2026-12-14. */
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
    private User user;

    @BeforeEach
    void signIn() {
        user = TestUsers.create(userService, "person-i@example.test");
        mockMvc = TestUsers.mockMvcFor(context, user);
    }

    @Test
    void aGoalKeepsItsStandAsAnOpeningAndLaterSavingGoesIntoItsPot() throws Exception {
        long goal = id(mockMvc.perform(post("/api/saving-goals").contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\": \"Urlaub\"}")));
        long item = id(mockMvc.perform(post("/api/planned-items").contentType(MediaType.APPLICATION_JSON).content("""
                {"name": "Urlaub sparen", "amount": -100, "saving": true, "rhythmUnit": "MONTH", "rhythmCount": 1,
                 "anchorDate": "2026-11-05", "entryMode": "MANUAL", "validFrom": "2026-11", "savingGoalId": %d}"""
                .formatted(goal))));
        pay(item, "2026-11-05");
        // Before the take-over the old calculation counts the saving booking of the item
        mockMvc.perform(get("/api/saving-goals")).andExpect(jsonPath("$[0].saved").value(100.0));

        mockMvc.perform(get("/api/transactions").param("month", "2026-12"))
                .andExpect(jsonPath("$[?(@.description == 'Anfangsstand Urlaub')].date",
                        everyItem(is("2026-12-14"))))
                .andExpect(jsonPath("$[?(@.description == 'Anfangsstand Urlaub' && @.amount < 0)]", hasSize(1)));
        mockMvc.perform(get("/api/saving-goals")).andExpect(jsonPath("$[0].saved").value(100.0));
        // The opening is no Sparen: November keeps its saving as Vermögensaufbau, December has no saving yet
        mockMvc.perform(get("/api/dashboard").param("month", "2026-11"))
                .andExpect(jsonPath("$.saving.actual").value(100.0))
                .andExpect(jsonPath("$.saving.pots").value(0.0));
        mockMvc.perform(get("/api/dashboard").param("month", "2026-12"))
                .andExpect(jsonPath("$.saving.actual").value(0.0));

        // A saving booking after the take-over goes into the pot of the goal
        pay(item, "2026-12-05");
        mockMvc.perform(get("/api/transactions").param("month", "2026-12")).andExpect(status().isOk());
        mockMvc.perform(get("/api/saving-goals")).andExpect(jsonPath("$[0].saved").value(200.0));
        mockMvc.perform(get("/api/dashboard").param("month", "2026-12"))
                .andExpect(jsonPath("$.saving.actual").value(100.0))
                .andExpect(jsonPath("$.saving.pots").value(100.0));
        // A second run books no second opening
        mockMvc.perform(get("/api/transactions").param("month", "2026-12"))
                .andExpect(jsonPath("$[?(@.description == 'Anfangsstand Urlaub' && @.amount < 0)]", hasSize(1)));
    }

    @Test
    void anExpenseFromAGoalTakesWhatTheGoalHasAndTheRestCountsInTheBudget() throws Exception {
        long goal = id(mockMvc.perform(post("/api/saving-goals").contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\": \"Urlaub\"}")));
        long item = id(mockMvc.perform(post("/api/planned-items").contentType(MediaType.APPLICATION_JSON).content("""
                {"name": "Urlaub sparen", "amount": -100, "saving": true, "rhythmUnit": "MONTH", "rhythmCount": 1,
                 "anchorDate": "2026-11-05", "entryMode": "MANUAL", "validFrom": "2026-11", "savingGoalId": %d}"""
                .formatted(goal))));
        pay(item, "2026-11-05");
        // The take-over runs when a page reads bookings
        mockMvc.perform(get("/api/transactions").param("month", "2026-12")).andExpect(status().isOk());
        mockMvc.perform(get("/api/saving-goals")).andExpect(jsonPath("$[0].saved").value(100.0));

        // Decision E42: the goal holds 100 €, so it pays 100 € of the 150 €; the other 50 € count in the budget. The
        // expense lies before the take-over day and still uses the opening stand
        long expense = id(mockMvc.perform(post("/api/transactions").contentType(MediaType.APPLICATION_JSON).content("""
                {"amount": -150, "description": "Ferienhaus", "date": "2026-12-12", "categoryId": %d,
                 "savingGoalId": %d}""".formatted(mobility(), goal))));
        mockMvc.perform(get("/api/transactions").param("month", "2026-12"))
                .andExpect(jsonPath("$[?(@.description == 'Aus Sparziel Urlaub' && @.amount < 0)].amount")
                        .value(-100.0))
                .andExpect(jsonPath("$[?(@.description == 'Aus Sparziel Urlaub' && @.amount < 0)].potSourceId")
                        .value((int) expense));
        mockMvc.perform(get("/api/saving-goals")).andExpect(jsonPath("$[0].saved").value(0.0));
        mockMvc.perform(get("/api/dashboard").param("month", "2026-12"))
                .andExpect(jsonPath("$.fromReserves").value(100.0))
                .andExpect(jsonPath("$.expenses.actual").value(150.0))
                .andExpect(jsonPath("$.categories[?(@.name == 'Mobilität')].actual").value(50.0));

        // Without the goal the silent transfer goes and the whole expense counts
        mockMvc.perform(put("/api/transactions/{id}", expense).contentType(MediaType.APPLICATION_JSON).content("""
                        {"amount": -150, "description": "Ferienhaus", "date": "2026-12-12", "categoryId": %d}"""
                        .formatted(mobility())))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/transactions").param("month", "2026-12"))
                .andExpect(jsonPath("$[?(@.description == 'Aus Sparziel Urlaub')]", hasSize(0)));
        mockMvc.perform(get("/api/saving-goals")).andExpect(jsonPath("$[0].saved").value(100.0));
    }

    // Decision E43: a transfer that counts as Sparen fulfils the term of a saving item chosen as "Geplante Sparrate"
    @Test
    void aSavingTransferFulfilsTheChosenTermOfASavingItem() throws Exception {
        long item = id(mockMvc.perform(post("/api/planned-items").contentType(MediaType.APPLICATION_JSON).content("""
                {"name": "Depot", "amount": -60, "saving": true, "rhythmUnit": "MONTH", "rhythmCount": 1,
                 "anchorDate": "2026-12-08", "entryMode": "MANUAL", "validFrom": "2026-12"}""")));
        mockMvc.perform(get("/api/terms").param("from", "2026-12-01").param("to", "2026-12-31"))
                .andExpect(jsonPath("$[?(@.name == 'Depot')].status").value("MISSED"));

        // A plain transfer cannot fulfil it
        mockMvc.perform(post("/api/transactions").contentType(MediaType.APPLICATION_JSON).content("""
                        {"amount": -60, "description": "Depot", "date": "2026-12-14", "transfer": true,
                         "replaces": {"itemId": %d, "date": "2026-12-08"}}""".formatted(item)))
                .andExpect(status().isBadRequest());

        long saving = id(mockMvc.perform(post("/api/transactions").contentType(MediaType.APPLICATION_JSON).content("""
                {"amount": -60, "description": "Depot", "date": "2026-12-14", "transfer": true, "saving": true,
                 "replaces": {"itemId": %d, "date": "2026-12-08"}}""".formatted(item))));
        mockMvc.perform(get("/api/terms").param("from", "2026-12-01").param("to", "2026-12-31"))
                .andExpect(jsonPath("$[?(@.name == 'Depot')].status").value("FULFILLED"))
                .andExpect(jsonPath("$[?(@.name == 'Depot')].transactionId").value((int) saving));
        mockMvc.perform(get("/api/dashboard").param("month", "2026-12"))
                .andExpect(jsonPath("$.saving.items[?(@.name == 'Depot')].actual").value(60.0));

        // Edited without a term the transfer keeps it while it counts as Sparen, and loses it as a plain transfer
        mockMvc.perform(put("/api/transactions/{id}", saving).contentType(MediaType.APPLICATION_JSON).content("""
                        {"amount": -60, "description": "Depot", "date": "2026-12-14", "transfer": true, "saving": true}"""))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/terms").param("from", "2026-12-01").param("to", "2026-12-31"))
                .andExpect(jsonPath("$[?(@.name == 'Depot')].status").value("FULFILLED"));
        mockMvc.perform(put("/api/transactions/{id}", saving).contentType(MediaType.APPLICATION_JSON).content("""
                        {"amount": -60, "description": "Depot", "date": "2026-12-14", "transfer": true}"""))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/terms").param("from", "2026-12-01").param("to", "2026-12-31"))
                .andExpect(jsonPath("$[?(@.name == 'Depot')].status").value("MISSED"));
    }

    @Test
    void aReserveOnASavingsAccountStartsWithItsOldStandAndIsUsedUpByThePayment() throws Exception {
        long tagesgeld = id(mockMvc.perform(post("/api/bank-accounts").contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\": \"Tagesgeld\", \"role\": \"SAVINGS\"}")));
        long kfz = item("Kfz-Versicherung", "2026-01");
        mockMvc.perform(put("/api/planned-items/{id}/reserve-account", kfz).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"accountId\": %d, \"mode\": \"ACCOUNT\"}".formatted(tagesgeld)))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/transactions").contentType(MediaType.APPLICATION_JSON).content("""
                        {"amount": -1200, "description": "Kfz-Versicherung", "date": "2026-12-10", "categoryId": %d}"""
                        .formatted(mobility())))
                .andExpect(status().isCreated());

        // The old calculation held twelve rates of 100 €; the payment uses them up silently on the savings account
        mockMvc.perform(get("/api/dashboard").param("month", "2026-12"))
                .andExpect(jsonPath("$.fromReserves").value(1200.0))
                .andExpect(jsonPath("$.categories[?(@.name == 'Mobilität')].actual").value(100.0));
        mockMvc.perform(get("/api/transactions").param("month", "2026-12"))
                .andExpect(jsonPath("$[?(@.description == 'Anfangsstand Rücklage Kfz-Versicherung')].accountId",
                        everyItem(is((int) tagesgeld))))
                .andExpect(jsonPath("$[?(@.description == 'Aus Rücklage Kfz-Versicherung')].accountId",
                        everyItem(is((int) tagesgeld))))
                .andExpect(jsonPath("$[?(@.description == 'Aus Rücklage Kfz-Versicherung' && @.amount < 0)]",
                        hasSize(1)));
        // A month before the take-over keeps the old calculation
        mockMvc.perform(get("/api/dashboard").param("month", "2026-11"))
                .andExpect(jsonPath("$.reserves[0].balance").value(1100.0));

        // A reserve that comes to the savings account later starts at 0 €
        long tuev = item("TÜV", "2026-01");
        mockMvc.perform(put("/api/planned-items/{id}/reserve-account", tuev).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"accountId\": %d, \"mode\": \"ACCOUNT\"}".formatted(tagesgeld)))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/transactions").param("month", "2026-12"))
                .andExpect(jsonPath("$[?(@.description == 'Anfangsstand Rücklage TÜV')]", hasSize(0)));
    }

    private long item(String name, String validFrom) throws Exception {
        return id(mockMvc.perform(post("/api/planned-items").contentType(MediaType.APPLICATION_JSON).content("""
                {"name": "%s", "amount": -1200, "categoryId": %d, "rhythmUnit": "MONTH", "rhythmCount": 12,
                 "anchorDate": "2026-12-10", "entryMode": "MANUAL", "validFrom": "%s"}"""
                .formatted(name, mobility(), validFrom))));
    }

    private void pay(long item, String date) throws Exception {
        mockMvc.perform(post("/api/terms/paid").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"itemId\": %d, \"date\": \"%s\"}".formatted(item, date)))
                .andExpect(status().isCreated());
    }

    private long mobility() {
        return categoryRepository.findAllByOwner(user).stream()
                .filter(c -> c.getName().equals("Mobilität")).findFirst().orElseThrow().getId();
    }

    private static long id(ResultActions result) throws Exception {
        return ((Number) JsonPath.read(result.andReturn().getResponse().getContentAsString(), "$.id")).longValue();
    }
}
