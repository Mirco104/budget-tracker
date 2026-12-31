package io.github.mirco104.budget.bankaccount;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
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
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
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

/** R100 to R103 (section 31) with the numbers of the mockup: today is 10 December 2026. */
@SpringBootTest
@Transactional
class AccountForecastControllerTest {

    @TestConfiguration
    static class FixedClock {
        @Bean
        @Primary
        Clock testClock() {
            return Clock.fixed(LocalDate.of(2026, 12, 10).atStartOfDay(ZoneId.of("Europe/Berlin")).toInstant(),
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
        user = TestUsers.create(userService, "person-g@example.test");
        mockMvc = TestUsers.mockMvcFor(context, user);
        giro = number(mockMvc.perform(get("/api/bank-accounts")), "$[0].id");
        tagesgeld = number(send("/api/bank-accounts", "{\"name\": \"Tagesgeld\", \"role\": \"SAVINGS\"}"), "$.id");
    }

    @Test
    void theBalanceOfTodayBecomesTheOneAtTheEndOfTheMonth() throws Exception {
        month("3120", "10000");
        long auto = goal("Auto", 2000, ", \"targetAmount\": 25000, \"targetDate\": \"2029-12-31\"");
        goal("Urlaub", 900, "");
        long saving = saving(auto);

        for (int ticked = 0; ticked < 2; ticked++) {
            forecast()
                    .andExpect(jsonPath("$.month").value("2026-12"))
                    .andExpect(jsonPath("$.accounts[0].forecast.monthEnd").value(4661.0))
                    .andExpect(jsonPath("$.accounts[0].forecast.budgets.list[0].name").value("Lebensmittel"))
                    .andExpect(jsonPath("$.accounts[0].forecast.budgets.list[0].planned").value(400.0))
                    .andExpect(jsonPath("$.accounts[0].forecast.budgets.amount").value(210.0))
                    .andExpect(jsonPath("$.accounts[0].forecast.free").value(4661.0))
                    .andExpect(jsonPath("$.accounts[0].forecast.shortage").isEmpty())
                    // 10,000 + 150, of which 2,150 and 900 are reserved
                    .andExpect(jsonPath("$.accounts[1].forecast.monthEnd").value(10150.0))
                    .andExpect(jsonPath("$.accounts[1].goals[*].amount").value(contains(2150.0, 900.0)))
                    .andExpect(jsonPath("$.accounts[1].forecast.goals").value(3050.0))
                    // 22,850 in 36 months, rounded up
                    .andExpect(jsonPath("$.accounts[1].goals[0].neededMonthly").value(635.0))
                    .andExpect(jsonPath("$.accounts[1].goals[0].reached").value(false))
                    .andExpect(jsonPath("$.accounts[1].forecast.free").value(7100.0))
                    .andExpect(jsonPath("$.total.monthEnd").value(14811.0))
                    .andExpect(jsonPath("$.total.free").value(11761.0))
                    .andExpect(jsonPath("$.total.missing").value(0));
            if (ticked == 0) {
                // R115: all accounts together, the transfer on both sides
                forecast().andExpect(jsonPath("$.total.incoming").value(2750.0))
                        .andExpect(jsonPath("$.total.outgoing").value(849.0))
                        .andExpect(jsonPath("$.total.budgets").value(210.0))
                        .andExpect(jsonPath("$.total.reserves").value(0.0))
                        .andExpect(jsonPath("$.total.goals").value(3050.0))
                        .andExpect(jsonPath("$.accounts[0].forecast.budgets.list[0].itemIds", hasSize(1)));
                forecast().andExpect(jsonPath("$.accounts[0].forecast.incoming.amount").value(2600.0))
                        .andExpect(jsonPath("$.accounts[0].forecast.outgoing.amount").value(849.0))
                        .andExpect(jsonPath("$.accounts[0].forecast.outgoing.terms[*].name")
                                .value(contains("Miete", "Sparen", "Strom", "Handy")))
                        .andExpect(jsonPath("$.accounts[0].forecast.outgoing.terms[1].otherAccount").value("Tagesgeld"))
                        .andExpect(jsonPath("$.accounts[0].forecast.outgoing.terms[1].tickable").value(true))
                        .andExpect(jsonPath("$.accounts[1].forecast.incoming.terms[0].otherAccount").value("Girokonto"));
                // Ticked off, only the balances of today change
                send("/api/terms/paid", "{\"itemId\": %d, \"date\": \"2026-12-15\", \"bookingDate\": \"2026-12-10\"}"
                        .formatted(saving)).andExpect(status().is2xxSuccessful());
            }
        }
        forecast().andExpect(jsonPath("$.accounts[0].balance").value(2970.0))
                .andExpect(jsonPath("$.accounts[1].balance").value(10150.0))
                .andExpect(jsonPath("$.accounts[1].forecast.incoming.terms", hasSize(0)));
    }

    // R101: the reserve without what it still pays this month; the next payment is the one after it
    @Test
    void aReserveIsNetOfThePaymentStillDue() throws Exception {
        month("3120", "10000");
        item("Kfz-Versicherung", "-120", "Versicherungen", 3, "2026-09-22");
        // Two shares of 40 for December are there, 120 are due on 22 December
        forecast().andExpect(jsonPath("$.accounts[0].forecast.reserves.amount").value(0.0))
                .andExpect(jsonPath("$.accounts[0].forecast.reserves.list", hasSize(0)));
        item("Rundfunkbeitrag", "-55.08", "Wohnen", 3, "2027-02-15");
        forecast().andExpect(jsonPath("$.accounts[0].forecast.reserves.amount").value(18.36))
                .andExpect(jsonPath("$.accounts[0].forecast.reserves.list[0].payment").value(55.08))
                .andExpect(jsonPath("$.accounts[0].forecast.reserves.list[0].nextDue").value("2027-02-15"));
    }

    // R102: no more can be reserved than what is free, and the message names it
    @Test
    void aGoalHoldsAtMostWhatIsFree() throws Exception {
        month("3120", "10000");
        long auto = goal("Auto", 2000, "");
        saving(auto);
        send("/api/saving-goals", "{\"name\": \"Urlaub\", \"accountId\": %d, \"reserved\": 8000.01}".formatted(tagesgeld))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("reserved"))
                .andExpect(jsonPath("$.errors[0].message").value("Höchstens 8.000,00 € auf Tagesgeld frei."));
        send("/api/saving-goals/preview", "{\"id\": %d, \"accountId\": %d, \"reserved\": 3000, \"targetAmount\": 4150, \"targetDate\": \"2027-06-30\"}"
                .formatted(auto, tagesgeld))
                .andExpect(jsonPath("$.free").value(7000.0))
                .andExpect(jsonPath("$.most").value(10000.0))
                // 4,150 - 3,000 - the 150 of this month in six months
                .andExpect(jsonPath("$.neededMonthly").value(167.0));
        change(auto, 10000).andExpect(status().isOk());
        change(auto, 10000.01).andExpect(status().isBadRequest());

        // The bank says less: the goal shows what fits, and an unchanged goal can still be saved
        balance(tagesgeld, "6000");
        forecast().andExpect(jsonPath("$.accounts[1].goals[0].amount").value(6150.0))
                .andExpect(jsonPath("$.accounts[1].forecast.free").value(0.0));
        mockMvc.perform(get("/api/saving-goals")).andExpect(jsonPath("$[0].reserved").value(6000.0));
        change(auto, 6000).andExpect(status().isOk());
        change(auto, 6000.01).andExpect(status().isBadRequest());
        change(auto, 5000).andExpect(status().isOk()).andExpect(jsonPath("$.reserved").value(5000.0));
    }

    // R102: what an expense takes beyond the free money leaves the goal of last, asked before it is saved
    @Test
    void anExpenseBeyondTheFreeMoneySaysWhichGoalGetsSmaller() throws Exception {
        month("3120", "10000");
        goal("Auto", 2000, "");
        goal("Urlaub", 900, "");
        String expense = "{\"amount\": -%d, \"description\": \"Auto\", \"date\": \"2026-12-10\", \"categoryId\": %d, \"accountId\": %d}";
        send("/api/transactions/effect", expense.formatted(8200, category("Mobilität"), tagesgeld))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[0].name").value("Auto"))
                .andExpect(jsonPath("$[0].amount").value(200.0))
                .andExpect(jsonPath("$[1].amount").value(900.0));
    }

    @Test
    void anExpenseWithinTheFreeMoneyChangesNoGoal() throws Exception {
        month("3120", "10000");
        goal("Auto", 2000, "");
        send("/api/transactions/effect", """
                {"amount": -8000, "description": "Rad", "date": "2026-12-10", "categoryId": %d, "accountId": %d}"""
                .formatted(category("Mobilität"), tagesgeld)).andExpect(jsonPath("$", hasSize(0)));
    }

    // R102: a goal pays what it shows, the rest counts in the budget
    @Test
    void aGoalPaysAtMostWhatItShows() throws Exception {
        month("3120", "1000");
        long goal = goal("Urlaub", 900, "");
        balance(tagesgeld, "400");
        mockMvc.perform(get("/api/pots/choices").param("date", "2026-12-10"))
                .andExpect(jsonPath("$.goals[0].available").value(400.0));
        long expense = number(send("/api/transactions", """
                {"amount": -600, "description": "Reise", "date": "2026-12-10", "categoryId": %d, "accountId": %d,
                 "savingGoalId": %d}""".formatted(category("Urlaub"), giro, goal))
                .andExpect(jsonPath("$.paidFrom.amount").value(400.0)), "$.id");
        mockMvc.perform(get("/api/pots/choices").param("date", "2026-12-10").param("transactionId", "" + expense))
                .andExpect(jsonPath("$.goals[0].available").value(400.0));
        mockMvc.perform(get("/api/transactions/{id}", expense)).andExpect(jsonPath("$.amount").value(-600.0));
    }

    // R103: the first shortage with its first day and lowest balance; the bell names the same
    @Test
    void theFirstShortageBeforeTheSalary() throws Exception {
        month("700", "10000");
        saving(null);
        forecast().andExpect(jsonPath("$.accounts[0].forecast.shortage.from").value("2026-12-15"))
                .andExpect(jsonPath("$.accounts[0].forecast.shortage.lowest").value(-149.0))
                .andExpect(jsonPath("$.accounts[0].forecast.shortage.limit").value(0.0));
        mockMvc.perform(get("/api/notifications"))
                .andExpect(jsonPath("$[?(@.kind == 'LOWER_LIMIT')].from").value(contains("2026-12-15")))
                .andExpect(jsonPath("$[?(@.kind == 'LOWER_LIMIT')].lowest").value(contains(-149.0)));
        // Without a limit only the page says so
        mockMvc.perform(put("/api/bank-accounts/{id}/lower-limit", giro).contentType(MediaType.APPLICATION_JSON)
                .content("{\"mode\": \"OFF\"}")).andExpect(status().is2xxSuccessful());
        forecast().andExpect(jsonPath("$.accounts[0].forecast.shortage.lowest").value(-149.0));
        mockMvc.perform(get("/api/notifications")).andExpect(jsonPath("$[?(@.kind == 'LOWER_LIMIT')]", hasSize(0)));
    }

    // R104: the booking of a later day names the term it fulfils, so the page shows both as one row
    @Test
    void aTermTickedOffForALaterDayStaysOneRow() throws Exception {
        balance(giro, "1000");
        balance(tagesgeld, "0");
        long rate = saving(null);
        send("/api/terms/paid", "{\"itemId\": %d, \"date\": \"2026-12-15\", \"bookingDate\": \"2026-12-20\"}".formatted(rate))
                .andExpect(status().is2xxSuccessful());
        for (String side : new String[] {"$.accounts[0].forecast.outgoing", "$.accounts[1].forecast.incoming"}) {
            forecast().andExpect(jsonPath(side + ".amount").value(150.0))
                    .andExpect(jsonPath(side + ".terms", hasSize(1)))
                    .andExpect(jsonPath(side + ".terms[0].itemId").value(rate))
                    .andExpect(jsonPath(side + ".terms[0].date").value("2026-12-15"))
                    .andExpect(jsonPath(side + ".terms[0].dueDate").value("2026-12-20"))
                    .andExpect(jsonPath(side + ".terms[0].tickable").value(false))
                    .andExpect(jsonPath(side + ".terms[0].booked").value(true));
        }
    }

    // R110: nothing is calculated with 0; a goal outside the app has no account
    @Test
    void anAccountWithoutABalanceHasNoForecast() throws Exception {
        balance(giro, "100");
        send("/api/saving-goals", "{\"name\": \"Bargeld\", \"reserved\": 50}").andExpect(status().isCreated());
        goal("Auto", 2000, "");
        send("/api/bank-accounts", "{\"name\": \"Depot\", \"role\": \"DEPOT\"}");
        forecast().andExpect(jsonPath("$.accounts[*].name").value(contains("Girokonto", "Depot", "Tagesgeld")))
                .andExpect(jsonPath("$.accounts[2].balance").isEmpty())
                .andExpect(jsonPath("$.accounts[2].forecast").isEmpty())
                .andExpect(jsonPath("$.accounts[2].goals[0].amount").value(2000.0))
                .andExpect(jsonPath("$.accounts[1].forecast").isEmpty())
                .andExpect(jsonPath("$.total.today").value(100.0))
                .andExpect(jsonPath("$.total.missing").value(1))
                .andExpect(jsonPath("$.outside[0].name").value("Bargeld"))
                .andExpect(jsonPath("$.outside[0].amount").value(50.0));
    }

    // R101 with R104 and R109: ticking off and undoing it moves nothing at the end of the month
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void tickingOffAndUndoingItKeepsTheEndOfTheMonth(boolean balanceOfToday) throws Exception {
        month("3120", "10000");
        long auto = goal("Auto", 2000, "");
        saving(auto);
        item("Verein", "-30", "Wohnen", 1, "2026-12-10");
        item("Kfz-Versicherung", "-120", "Versicherungen", 3, "2026-09-22");
        send("/api/planned-items", """
                {"name": "Werktag", "amount": -45, "categoryId": %d, "rhythmUnit": "MONTH", "rhythmCount": 1,
                 "anchorDate": "2026-12-19", "workdaysOnly": true, "entryMode": "TICK", "validFrom": "2026-12"}"""
                .formatted(category("Wohnen"))).andExpect(status().isCreated());
        if (balanceOfToday) {
            balance(giro, "3120");
            balance(tagesgeld, "10000");
        }
        List<Map<String, Object>> terms = openTerms();
        assertThat(terms).hasSize(8);
        String before = monthEnd();
        for (Map<String, Object> term : terms) {
            tick(term);
            assertThat(monthEnd()).as("ticked " + term.get("name")).isEqualTo(before);
            untick(term);
            assertThat(monthEnd()).as("undone " + term.get("name")).isEqualTo(before);
            tick(term);
        }
        assertThat(monthEnd()).isEqualTo(before);
        assertThat(openTerms()).isEmpty();

        // The bank confirms the balances after the ticks: still the same
        String today = forecast().andReturn().getResponse().getContentAsString();
        balance(giro, JsonPath.read(today, "$.accounts[0].balance").toString());
        balance(tagesgeld, JsonPath.read(today, "$.accounts[1].balance").toString());
        assertThat(monthEnd()).isEqualTo(before);
    }

    // The bank says 1,000 after the tick: undoing it means the 30 are not in it yet, and ticking again changes nothing
    @Test
    void undoingATickTheBalanceContainsPlansItAgain() throws Exception {
        item("Verein", "-30", "Wohnen", 1, "2026-12-10");
        Map<String, Object> term = openTerms().get(0);
        tick(term);
        balance(giro, "1000");
        forecast().andExpect(jsonPath("$.accounts[0].forecast.monthEnd").value(1000.0));
        for (int i = 0; i < 2; i++) {
            untick(term);
            forecast().andExpect(jsonPath("$.accounts[0].forecast.monthEnd").value(970.0));
            tick(term);
            forecast().andExpect(jsonPath("$.accounts[0].forecast.monthEnd").value(970.0));
        }
    }

    private List<Map<String, Object>> openTerms() throws Exception {
        return JsonPath.read(mockMvc.perform(get("/api/terms").param("from", "2026-12-01").param("to", "2026-12-31"))
                .andReturn().getResponse().getContentAsString(), "$[?(@.open == true)]");
    }

    private void tick(Map<String, Object> term) throws Exception {
        send("/api/terms/paid", "{\"itemId\": %s, \"date\": \"%s\"}".formatted(term.get("itemId"), term.get("date")))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.date").value("2026-12-10"));
    }

    private void untick(Map<String, Object> term) throws Exception {
        mockMvc.perform(delete("/api/terms/paid").param("itemId", term.get("itemId").toString())
                .param("date", term.get("date").toString())).andExpect(status().isNoContent());
    }

    /** End of the month, free money, reserves and goals of every account and of all. */
    private String monthEnd() throws Exception {
        String json = forecast().andReturn().getResponse().getContentAsString();
        return List.of("$.total.monthEnd", "$.total.free", "$.accounts[*].forecast.monthEnd", "$.accounts[*].forecast.free",
                "$.accounts[*].forecast.reserves.amount", "$.accounts[*].goals[*].amount").stream()
                .map(path -> path + "=" + JsonPath.read(json, path)).toList().toString();
    }

    /** The accounts, planned payments and the budget of the mockup, without the saving. */
    private void month(String everyday, String savings) throws Exception {
        item("Miete", "-620", "Wohnen", 1, "2026-12-15");
        item("Strom", "-64", "Wohnen", 1, "2026-12-15");
        item("Handy", "-15", "Wohnen", 1, "2026-12-20");
        item("Gehalt", "2600", "Gehalt/Lohn (netto)", 1, "2026-12-28");
        send("/api/planned-items", """
                {"name": "Lebensmittel", "amount": -400, "categoryId": %d, "validFrom": "2026-12"}"""
                .formatted(category("Lebensmittel"))).andExpect(status().isCreated());
        send("/api/transactions", """
                {"amount": -190, "description": "Einkauf", "date": "2026-12-05", "categoryId": %d}"""
                .formatted(category("Lebensmittel"))).andExpect(status().isCreated());
        balance(giro, "2026-12-09", everyday);
        balance(tagesgeld, "2026-12-09", savings);
    }

    private void item(String name, String amount, String category, int months, String anchor) throws Exception {
        send("/api/planned-items", """
                {"name": "%s", "amount": %s, "categoryId": %d, "rhythmUnit": "MONTH", "rhythmCount": %d, "anchorDate": "%s",
                 "entryMode": "TICK", "validFrom": "2026-%s"}"""
                .formatted(name, amount, category(category), months, anchor, anchor.startsWith("2026-12") || anchor.startsWith("2027") ? "12" : "11"))
                .andExpect(status().isCreated());
    }

    private long saving(Long goal) throws Exception {
        return number(send("/api/planned-items", """
                {"name": "Sparen", "amount": 150, "saving": true, "accountId": %d, "targetAccountId": %d, "savingGoalId": %s,
                 "rhythmUnit": "MONTH", "rhythmCount": 1, "anchorDate": "2026-12-15", "entryMode": "TICK",
                 "validFrom": "2026-12"}""".formatted(giro, tagesgeld, goal)).andExpect(status().isCreated()), "$.id");
    }

    private long goal(String name, int reserved, String more) throws Exception {
        return number(send("/api/saving-goals", "{\"name\": \"%s\", \"accountId\": %d, \"reserved\": %d%s}"
                .formatted(name, tagesgeld, reserved, more)).andExpect(status().isCreated()), "$.id");
    }

    private ResultActions change(long goal, double reserved) throws Exception {
        return mockMvc.perform(put("/api/saving-goals/{id}", goal).contentType(MediaType.APPLICATION_JSON)
                .content(String.format(java.util.Locale.ROOT,
                        "{\"name\": \"Auto\", \"accountId\": %d, \"reserved\": %.2f}", tagesgeld, reserved)));
    }

    private void balance(long account, String amount) throws Exception {
        balance(account, "2026-12-10", amount);
    }

    private void balance(long account, String date, String amount) throws Exception {
        send("/api/bank-accounts/" + account + "/balances", "{\"date\": \"%s\", \"amount\": %s}".formatted(date, amount))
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
