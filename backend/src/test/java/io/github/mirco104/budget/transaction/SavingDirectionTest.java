package io.github.mirco104.budget.transaction;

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

/** R48 to R50 (section 27): Sparen as the direction of a transfer, its category and what a transfer is for (R91, section 30). */
@SpringBootTest
@Transactional
class SavingDirectionTest {

    @TestConfiguration
    static class FixedClock {
        @Bean
        @Primary
        Clock testClock() {
            return Clock.fixed(LocalDate.of(2026, 11, 15).atStartOfDay(ZoneId.of("Europe/Berlin")).toInstant(),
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
    private long urlaub;
    private long giro;
    private long tagesgeld;

    @BeforeEach
    void signIn() throws Exception {
        User user = TestUsers.create(userService, "person-g@example.test");
        mockMvc = TestUsers.mockMvcFor(context, user);
        urlaub = categoryRepository.findAllByOwner(user).stream()
                .filter(c -> c.getName().equals("Urlaub")).findFirst().orElseThrow().getId();
        giro = id(mockMvc.perform(get("/api/bank-accounts")), "$[0].id");
        tagesgeld = id(mockMvc.perform(post("/api/bank-accounts").contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\": \"Tagesgeld\", \"role\": \"SAVINGS\"}")), "$.id");
    }

    // R50: a transfer that counts as Sparen may have a category, any other transfer none
    @Test
    void onlySparenMayHaveACategory() throws Exception {
        transfer("""
                {"amount": 200, "description": "Urlaub", "date": "2026-10-05", "saving": true, "categoryId": %d,
                 "accountId": %d, "targetAccountId": %d}""".formatted(urlaub, giro, tagesgeld))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.categoryId").value(urlaub))
                .andExpect(jsonPath("$.savingAmount").value(200.0));
        transfer("""
                {"amount": 200, "description": "Umbuchung", "date": "2026-10-05", "transfer": true, "categoryId": %d,
                 "accountId": %d, "targetAccountId": %d}""".formatted(urlaub, giro, tagesgeld))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("categoryId"));
        // A category on Sparen counts as no expense
        mockMvc.perform(get("/api/dashboard").param("month", "2026-10"))
                .andExpect(jsonPath("$.expenses.actual").value(0.0))
                .andExpect(jsonPath("$.saving.actual").value(200.0));
    }

    // R49: back from set-aside to available money is Entsparen and counts negative, netted with the saving
    @Test
    void entsparenCountsNegative() throws Exception {
        transfer("""
                {"amount": 200, "description": "Aufs Tagesgeld", "date": "2026-10-05", "saving": true,
                 "accountId": %d, "targetAccountId": %d}""".formatted(giro, tagesgeld))
                .andExpect(jsonPath("$.savingAmount").value(200.0));
        transfer("""
                {"amount": 50, "description": "Zurück", "date": "2026-10-10", "saving": true,
                 "accountId": %d, "targetAccountId": %d}""".formatted(tagesgeld, giro))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.amount").value(-50.0))
                .andExpect(jsonPath("$.savingAmount").value(-50.0));

        mockMvc.perform(get("/api/dashboard").param("month", "2026-10"))
                .andExpect(jsonPath("$.saving.actual").value(150.0));
        // Both sides of the pair show the saving of the whole transfer
        mockMvc.perform(get("/api/transactions").param("month", "2026-10"))
                .andExpect(jsonPath("$[?(@.amount == 50.0)].savingAmount").value(-50.0));
    }

    // E31: the chosen direction wins over the accounts
    @Test
    void theChosenDirectionDecides() throws Exception {
        // To an account not kept in the app (an outside depot) chosen as Sparen
        transfer("""
                {"amount": 100, "description": "Depot", "date": "2026-10-05", "saving": true, "withdrawal": false,
                 "accountId": %d}""".formatted(giro))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.savingAmount").value(100.0));
        // Girokonto to Tagesgeld chosen as Entsparen
        transfer("""
                {"amount": 30, "description": "Korrektur", "date": "2026-10-06", "saving": true, "withdrawal": true,
                 "accountId": %d, "targetAccountId": %d}""".formatted(giro, tagesgeld))
                .andExpect(jsonPath("$.savingAmount").value(-30.0));
        mockMvc.perform(get("/api/dashboard").param("month", "2026-10"))
                .andExpect(jsonPath("$.saving.actual").value(70.0));
    }

    // R91: a transfer within one account does not exist any more
    @Test
    void fromAndToAreDifferentAccounts() throws Exception {
        transfer("""
                {"amount": 100, "description": "Urlaub", "date": "2026-10-05", "saving": true,
                 "accountId": %d, "targetAccountId": %d}""".formatted(giro, giro))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("targetAccountId"));
    }

    // R88, R91: "Für" a saving goal moves its stand, both sides name it, and without the tick there is none
    @Test
    void aTransferForAGoalMovesItsStand() throws Exception {
        long goal = goal("{\"name\": \"Urlaub\", \"accountId\": %d}".formatted(tagesgeld));
        long id = id(transfer("""
                {"amount": 300, "description": "Urlaub", "date": "2026-10-05", "saving": true, "savingGoalId": %d,
                 "accountId": %d, "targetAccountId": %d}""".formatted(goal, giro, tagesgeld))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.purpose.kind").value("GOAL"))
                .andExpect(jsonPath("$.purpose.name").value("Urlaub"))
                .andExpect(jsonPath("$.savingGoalId").value(goal)), "$.id");
        transfer("""
                {"amount": 100, "description": "Zurück", "date": "2026-10-20", "saving": true, "savingGoalId": %d,
                 "accountId": %d, "targetAccountId": %d}""".formatted(goal, tagesgeld, giro))
                .andExpect(status().isCreated());
        mockMvc.perform(get("/api/transactions").param("month", "2026-10"))
                .andExpect(jsonPath("$[?(@.purpose.name == 'Urlaub')].length()").value(org.hamcrest.Matchers.hasSize(4)));
        mockMvc.perform(get("/api/saving-goals")).andExpect(jsonPath("$[0].saved").value(200.0));
        mockMvc.perform(get("/api/dashboard").param("month", "2026-10"))
                .andExpect(jsonPath("$.saving.actual").value(200.0))
                .andExpect(jsonPath("$.saving.lines[0].name").value("Urlaub"))
                .andExpect(jsonPath("$.saving.lines[0].amount").value(200.0));

        mockMvc.perform(put("/api/transactions/{id}", id).contentType(MediaType.APPLICATION_JSON).content("""
                        {"amount": -300, "description": "Urlaub", "date": "2026-10-05", "transfer": true,
                         "savingGoalId": %d}""".formatted(goal)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("savingGoalId"));
        transfer("""
                {"amount": 100, "description": "Urlaub", "date": "2026-10-05", "saving": true, "savingGoalId": 999999,
                 "accountId": %d, "targetAccountId": %d}""".formatted(giro, tagesgeld))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("savingGoalId"));
    }

    // R91, R92: a transfer for a reserve only says where the money lies
    @Test
    void aTransferForAReserveIsNoSavingAndLeavesItsStand() throws Exception {
        String item = mockMvc.perform(post("/api/planned-items").contentType(MediaType.APPLICATION_JSON).content("""
                        {"name": "Kfz-Versicherung", "amount": -600, "categoryId": %d, "rhythmUnit": "MONTH",
                         "rhythmCount": 12, "anchorDate": "2027-03-01", "entryMode": "MANUAL", "validFrom": "2026-10"}"""
                        .formatted(urlaub)))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        String key = JsonPath.read(item, "$.itemKey");
        transfer("""
                {"amount": 150, "description": "Kfz", "date": "2026-11-02", "saving": true, "reserveItemKey": "%s",
                 "accountId": %d, "targetAccountId": %d}""".formatted(key, giro, tagesgeld))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.purpose.kind").value("RESERVE"))
                .andExpect(jsonPath("$.purpose.name").value("Kfz-Versicherung"));
        mockMvc.perform(get("/api/dashboard").param("month", "2026-11"))
                .andExpect(jsonPath("$.saving.actual").value(0.0))
                .andExpect(jsonPath("$.saving.reserves").value(50.0))
                .andExpect(jsonPath("$.reserves[0].balance").value(100.0));
    }

    // R93: the leftover counts for the goal and as Gespart on the last day of its month, nothing is booked
    @Test
    void closingAMonthAssignsTheLeftoverWithoutABooking() throws Exception {
        long gehalt = categoryRepository.findAll().stream().filter(c -> c.getName().startsWith("Gehalt"))
                .map(c -> c.getId()).max(Long::compare).orElseThrow();
        transfer("""
                {"amount": 1000, "description": "Gehalt", "date": "2026-10-01", "categoryId": %d}""".formatted(gehalt));
        long goal = goal("{\"name\": \"Urlaub\", \"targetAmount\": 2000}");
        mockMvc.perform(get("/api/dashboard").param("month", "2026-11"))
                .andExpect(jsonPath("$.openLeftover.month").value("2026-10"))
                .andExpect(jsonPath("$.openLeftover.amount").value(1000.0));

        for (int i = 0; i < 2; i++) {
            mockMvc.perform(post("/api/month-closings/{month}", "2026-10").contentType(MediaType.APPLICATION_JSON)
                            .content("{\"savingGoalId\": %d}".formatted(goal)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.leftover").value(1000.0));
        }
        mockMvc.perform(get("/api/transactions").param("month", "2026-10")).andExpect(jsonPath("$.length()").value(1));
        mockMvc.perform(get("/api/saving-goals")).andExpect(jsonPath("$[0].saved").value(1000.0));
        mockMvc.perform(get("/api/dashboard").param("month", "2026-10"))
                .andExpect(jsonPath("$.saving.actual").value(1000.0))
                .andExpect(jsonPath("$.saving.lines[0].name").value("Urlaub"));
        mockMvc.perform(get("/api/dashboard").param("month", "2026-11")).andExpect(jsonPath("$.openLeftover").isEmpty());
        mockMvc.perform(get("/api/saving-goals/{id}/history", goal))
                .andExpect(jsonPath("$[0].kind").value("LEFTOVER"))
                .andExpect(jsonPath("$[0].date").value("2026-10-31"))
                .andExpect(jsonPath("$[0].text").value("Rest Oktober 2026"));

        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .delete("/api/month-closings/{month}", "2026-10"))
                .andExpect(status().isNoContent());
        mockMvc.perform(get("/api/saving-goals")).andExpect(jsonPath("$[0].saved").value(0.0));
        mockMvc.perform(get("/api/month-closings/{month}", "2026-10")).andExpect(jsonPath("$.leftover").value(1000.0));
    }

    // Decision E43: a transfer that counts as Sparen fulfils the term of a saving item chosen as "Geplante Sparrate"
    @Test
    void aSavingTransferFulfilsTheChosenTermOfASavingItem() throws Exception {
        long item = id(mockMvc.perform(post("/api/planned-items").contentType(MediaType.APPLICATION_JSON).content("""
                {"name": "Reise", "amount": 60, "saving": true, "rhythmUnit": "MONTH", "rhythmCount": 1,
                 "anchorDate": "2026-10-08", "entryMode": "MANUAL", "validFrom": "2026-10"}"""))
                .andExpect(status().isCreated()), "$.id");
        String body = """
                {"amount": -60, "description": "Reise", "date": "2026-10-14", "transfer": true%s}""";
        String term = ", \"replaces\": {\"itemId\": %d, \"date\": \"2026-10-08\"}".formatted(item);
        // A plain transfer cannot fulfil it
        transfer(body.formatted(term)).andExpect(status().isBadRequest());

        long saving = id(transfer(body.formatted(", \"saving\": true" + term)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.purpose.name").value("Reise")), "$.id");
        term("FULFILLED");
        mockMvc.perform(get("/api/saving-goals")).andExpect(jsonPath("$[0].saved").value(60.0));
        mockMvc.perform(get("/api/dashboard").param("month", "2026-10"))
                .andExpect(jsonPath("$.saving.lines[0].name").value("Reise"))
                .andExpect(jsonPath("$.saving.lines[0].amount").value(60.0));

        // Edited without a term the transfer keeps it while it counts as Sparen, and loses it as a plain transfer
        edit(saving, body.formatted(", \"saving\": true"));
        term("FULFILLED");
        edit(saving, body.formatted(""));
        term("MISSED");
        mockMvc.perform(get("/api/saving-goals")).andExpect(jsonPath("$[0].saved").value(0.0));
    }

    private void edit(long id, String body) throws Exception {
        mockMvc.perform(put("/api/transactions/{id}", id).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk());
    }

    private void term(String status) throws Exception {
        mockMvc.perform(get("/api/terms").param("from", "2026-10-01").param("to", "2026-10-31"))
                .andExpect(jsonPath("$[0].status").value(status));
    }

    private long goal(String body) throws Exception {
        return id(mockMvc.perform(post("/api/saving-goals").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()), "$.id");
    }

    private ResultActions transfer(String body) throws Exception {
        return mockMvc.perform(post("/api/transactions").contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private static long id(ResultActions result, String path) throws Exception {
        return ((Number) JsonPath.read(result.andReturn().getResponse().getContentAsString(), path)).longValue();
    }
}
