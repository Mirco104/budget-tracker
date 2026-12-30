package io.github.mirco104.budget.pot;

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

/** Sections 30 and 31: saving goals with their Sparraten and what goals and reserves pay. */
@SpringBootTest
@Transactional
class PotControllerTest {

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
    private User user;
    private long giro;
    private long tagesgeld;

    @Autowired
    private io.github.mirco104.budget.goal.SavingGoalRepository goalRepository;

    @BeforeEach
    void signIn() throws Exception {
        user = TestUsers.create(userService, "person-g@example.test");
        mockMvc = TestUsers.mockMvcFor(context, user);
        giro = number(mockMvc.perform(get("/api/bank-accounts")), "$[0].id");
        tagesgeld = number(send("/api/bank-accounts", "{\"name\": \"Tagesgeld\", \"role\": \"SAVINGS\"}"), "$.id");
    }

    private void plannedFor(String name, String month, double... amounts) throws Exception {
        String plan = mockMvc.perform(get("/api/plan").param("month", month)).andReturn().getResponse().getContentAsString();
        java.util.List<Double> found = JsonPath.read(plan, "$.items[?(@.name == '" + name + "')].amount");
        org.assertj.core.api.Assertions.assertThat(found.stream().map(Math::abs).toList())
                .isEqualTo(java.util.Arrays.stream(amounts).boxed().toList());
    }

    // Decision 189
    @Test
    void aDateInThePastAndATooBigAmountSaySo() throws Exception {
        String body = "{\"name\": \"Urlaub\", \"targetAmount\": %s, \"targetDate\": %s}";
        send("/api/saving-goals", body.formatted("100", "\"2026-11-14\"")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[?(@.field == \'targetDate\')].message").value(contains("Das Datum liegt in der Vergangenheit.")));
        send("/api/saving-goals", body.formatted("10000000000", "null")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[?(@.field == \'targetAmount\')].message").value(contains("Der Betrag ist zu groß.")));
        send("/api/saving-goals", body.formatted("1.234", "null")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[?(@.field == \'targetAmount\')].message").value(contains("Der Betrag darf höchstens 2 Nachkommastellen haben.")));
        long goal = number(send("/api/saving-goals", body.formatted("100", "\"2026-11-15\""))
                .andExpect(status().isCreated()), "$.id");
        goalRepository.findById(goal).orElseThrow().update("Urlaub", new java.math.BigDecimal("100.00"),
                java.time.LocalDate.parse("2026-10-31"));
        goalRepository.flush();
        // The old date stays while something else changes
        change(goal, body.formatted("200", "\"2026-10-31\"")).andExpect(status().isOk());
        change(goal, body.formatted("200", "\"2026-10-30\"")).andExpect(status().isBadRequest());
    }

    // Decision 185: what the goal paid of the variable expenses is none of the budgets; the reserve pays a fixed one
    @Test
    void theVariableExpensesFromTheBudget() throws Exception {
        book("-80", "Einkauf", "2026-11-02", "Lebensmittel", "");
        reserve("2026-11-10");
        book("-600", "Kfz-Versicherung", "2026-11-10", "Versicherungen", "");
        pay(goal("Urlaub", "1060"), "1100");
        dashboard().andExpect(jsonPath("$.expenses.recurring").value(600.0))
                .andExpect(jsonPath("$.expenses.oneOff").value(1180.0))
                // 80 and the 40 the goal lacks
                .andExpect(jsonPath("$.expenses.oneOffFromBudget").value(120.0));
    }

    // Decision 191, hand-calculated: Übersicht, "Meine Finanzen" and Auswertung compare the same amounts with the budgets
    @Test
    void everyComparisonWithABudgetLeavesOutWhatGoalsAndReservesPaid() throws Exception {
        budget("Essen", 100, "Lebensmittel");
        budget("Reisen", 50, "Urlaub");
        book("-80", "Einkauf", "2026-11-02", "Lebensmittel", "");
        reserve("2026-11-10");
        // The reserve has eleven shares of 50, so 50 of the 600 are missing
        book("-600", "Kfz-Versicherung", "2026-11-10", "Versicherungen", "");
        pay(goal("Urlaub", "1060"), "1100");

        // Übersicht; the card of "Meine Finanzen" shows budget.actual of budget.target
        dashboard().andExpect(jsonPath("$.expenses.actual").value(1780.0))
                .andExpect(jsonPath("$.expenses.oneOff").value(1180.0))
                .andExpect(jsonPath("$.expenses.oneOffFromBudget").value(120.0))
                .andExpect(jsonPath("$.budget.oneOff").value(120.0))
                // The missing 50 and the share of 50
                .andExpect(jsonPath("$.budget.recurring").value(100.0))
                .andExpect(jsonPath("$.budget.actual").value(220.0))
                .andExpect(jsonPath("$.budget.target").value(200.0))
                .andExpect(jsonPath("$.categories[?(@.name == 'Urlaub')].actual").value(contains(40.0)));

        String evaluation = "$.expenses[?(@.name == 'Urlaub')]";
        mockMvc.perform(get("/api/evaluation").param("from", "2026-11").param("to", "2026-11"))
                .andExpect(jsonPath("$.plan.variable.actual").value(120.0))
                .andExpect(jsonPath("$.plan.variable.plan").value(150.0))
                .andExpect(jsonPath("$.plan.variable.monthsInPlan").value(1))
                .andExpect(jsonPath("$.plan.fixed.actual").value(100.0))
                .andExpect(jsonPath("$.plan.fixed.plan").value(50.0))
                .andExpect(jsonPath(evaluation + ".budgetMonths").value(contains(1)))
                .andExpect(jsonPath(evaluation + ".months[0].variable").value(contains(40.0)))
                // What was spent stays whole
                .andExpect(jsonPath(evaluation + ".months[0].amount").value(contains(1100.0)))
                .andExpect(jsonPath(evaluation + ".averageVariable").value(contains(1100.0)))
                .andExpect(jsonPath("$.averages.variable").value(1180.0))
                .andExpect(jsonPath("$.history[0].expenses").value(1780.0));

        // The course stands beside the budgets, everything else on the page is spending
        mockMvc.perform(get("/api/evaluation/spending").param("from", "2026-11").param("to", "2026-11"))
                .andExpect(jsonPath("$.course.budgets").value(150.0))
                .andExpect(jsonPath("$.course.days[14].average").value(120.0))
                .andExpect(jsonPath("$.course.days[14].compare").value(120.0))
                .andExpect(jsonPath("$.total").value(1180.0))
                .andExpect(jsonPath("$.largest[0].amount").value(1100.0));
    }

    private void budget(String name, int amount, String category) throws Exception {
        send("/api/planned-items", "{\"name\": \"%s\", \"amount\": -%d, \"categoryId\": %d, \"validFrom\": \"2026-01\"}"
                .formatted(name, amount, category(category))).andExpect(status().isCreated());
    }

    // R36: between two balances only what is not booked is variable, so a payment from a goal is no part of it
    @Test
    void theVariableCostsFromTheBalancesLeaveOutWhatAGoalPaid() throws Exception {
        String balance = "{\"date\": \"%s\", \"amount\": %s}";
        send("/api/bank-accounts/" + giro + "/balances", balance.formatted("2026-10-31", "2000"))
                .andExpect(status().is2xxSuccessful());
        pay(goal("Urlaub", "500"), "480");
        // 2,000 - 480 for the journey - 120 not booked
        send("/api/bank-accounts/" + giro + "/balances", balance.formatted("2026-11-15", "1400"))
                .andExpect(status().is2xxSuccessful());
        mockMvc.perform(get("/api/accounts/variable").param("month", "2026-11"))
                .andExpect(jsonPath("$.amount").value(120.0));
    }

    // R92 with hand-calculated numbers: whoever sets money aside only in a goal and a reserve has as much left as before
    @Test
    void uebrigIsTheSameAsWithBookings() throws Exception {
        book("3000", "Gehalt", "2026-11-01", "Gehalt/Lohn (netto)", "");
        book("-1000", "Einkauf", "2026-11-02", "Lebensmittel", "");
        reserve("2026-11-10");
        long goal = goal("Urlaub", "300");
        send("/api/transactions", """
                {"amount": 200, "description": "Urlaub", "date": "2026-11-05", "saving": true, "savingGoalId": %d,
                 "accountId": %d, "targetAccountId": %d}""".formatted(goal, giro, tagesgeld))
                .andExpect(status().isCreated());
        // 3,000 - 1,000 - 200 saved - 50 share of the reserve
        left(1750.0);
        // The insurance: eleven shares of 50 pay 550, the other 50 are missing in the budget
        book("-600", "Kfz-Versicherung", "2026-11-10", "Versicherungen", "")
                .andExpect(jsonPath("$.paidFrom.kind").value("RESERVE"))
                .andExpect(jsonPath("$.paidFrom.name").value("Kfz-Versicherung"))
                .andExpect(jsonPath("$.paidFrom.amount").value(550.0));
        left(1700.0);
        // A holiday of 450 from the goal, which has 500
        pay(goal, "450");
        left(1700.0);
        dashboard()
                .andExpect(jsonPath("$.expenses.actual").value(2050.0))
                .andExpect(jsonPath("$.expenses.fromSetAside").value(1000.0))
                .andExpect(jsonPath("$.expenses.fromBudget").value(1050.0))
                .andExpect(jsonPath("$.saving.actual").value(200.0))
                .andExpect(jsonPath("$.saving.reserves").value(50.0));
    }

    // R90: the choices leave out the effect of the booking to edit
    @Test
    void theChoicesWithoutTheBookingToEdit() throws Exception {
        long goal = goal("Urlaub", "500");
        reserve("2026-11-20");
        long expense = pay(goal, "480");
        mockMvc.perform(get("/api/pots/choices").param("date", "2026-11-15"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.goals[0].available").value(20.0))
                .andExpect(jsonPath("$.goals[0].accountId").value(tagesgeld))
                .andExpect(jsonPath("$.terms[0].name").value("Kfz-Versicherung"))
                .andExpect(jsonPath("$.terms[0].amount").value(600.0))
                .andExpect(jsonPath("$.terms[0].reserve").value(550.0))
                .andExpect(jsonPath("$.reserves[0].available").value(550.0))
                .andExpect(jsonPath("$.reserves[0].monthly").value(50.0));
        mockMvc.perform(get("/api/pots/choices").param("date", "2026-11-15").param("transactionId", "" + expense))
                .andExpect(jsonPath("$.goals[0].available").value(500.0));
    }

    // R90: "Budget des Monats" (noReserve) takes the expense out of a goal, a chosen reserve and the one of its term
    @Test
    void theBudgetGoesBeforeAGoalAndAReserve() throws Exception {
        long goal = goal("Urlaub", "500");
        String key = reserve("2026-11-20");
        for (String source : new String[] {"\"savingGoalId\": " + goal, "\"reserveItemKey\": \"" + key + "\""}) {
            long expense = number(book("-100", "Reise", "2026-11-15", "Urlaub", ", " + source)
                    .andExpect(jsonPath("$.paidFrom.amount").value(100.0)), "$.id");
            mockMvc.perform(put("/api/transactions/{id}", expense).contentType(MediaType.APPLICATION_JSON).content("""
                            {"amount": -100, "description": "Reise", "date": "2026-11-15", "categoryId": %d,
                             "accountId": %d, "noReserve": true, %s}""".formatted(category("Urlaub"), giro, source)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.paidFrom").isEmpty())
                    .andExpect(jsonPath("$.savingGoalId").isEmpty())
                    .andExpect(jsonPath("$.reserveItemKey").isEmpty());
        }
        goals().andExpect(jsonPath("$[0].reserved").value(500.0));
    }

    private long savings(String name) throws Exception {
        return number(send("/api/bank-accounts", "{\"name\": \"%s\", \"role\": \"SAVINGS\"}".formatted(name)), "$.id");
    }

    // R98: a Sparrate stands alone; it may name a goal on its target account, and several may name the same one
    @Test
    void aSparrateNamesAGoalOnlyWhenTheUserChoosesOne() throws Exception {
        rate("Tagesgeld", 100, null).andExpect(status().isCreated()).andExpect(jsonPath("$.savingGoalId").isEmpty());
        goals().andExpect(jsonPath("$", hasSize(0)));
        long goal = goal("Auto", "0");
        rate("Auto", 50, goal).andExpect(status().isCreated()).andExpect(jsonPath("$.savingGoalName").value("Auto"));
        rate("Auto 2", 30, goal).andExpect(status().isCreated());

        long elsewhere = number(send("/api/saving-goals", "{\"name\": \"Rad\", \"accountId\": %d}"
                .formatted(savings("Zweitkonto"))), "$.id");
        rate("Rad", 10, elsewhere).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("savingGoalId"));

        // R106: the page Sparen shows them by account, the reserves beside them
        mockMvc.perform(get("/api/savings-plans/flow"))
                .andExpect(jsonPath("$.rate").value(180.0))
                .andExpect(jsonPath("$.accounts").value(180.0))
                .andExpect(jsonPath("$.accountList[0].name").value("Auto"))
                .andExpect(jsonPath("$.accountList[0].goalName").value("Auto"))
                .andExpect(jsonPath("$.accountList[0].fromAccount").value("Girokonto"))
                .andExpect(jsonPath("$.accountList[2].toAccount").value("Tagesgeld"))
                .andExpect(jsonPath("$.accountList[2].goalName").isEmpty());
    }

    // R99: ticking a Sparrate off fills its goal; "Heute reserviert" stores the difference, so an expense deleted later
    // gives its money back
    @Test
    void theGoalGrowsWithItsSparrateAndByHand() throws Exception {
        long goal = goal("Urlaub", "100");
        tick(number(rate("Urlaub", 50, goal), "$.id"));
        goals().andExpect(jsonPath("$[0].reserved").value(150.0));
        change(goal, "{\"name\": \"Reise\", \"accountId\": %d, \"reserved\": 680}".formatted(tagesgeld))
                .andExpect(status().isOk()).andExpect(jsonPath("$.reserved").value(680.0));
        long expense = pay(goal, "480");
        goals().andExpect(jsonPath("$[0].reserved").value(200.0)).andExpect(jsonPath("$[0].name").value("Reise"));
        mockMvc.perform(delete("/api/transactions/{id}", expense)).andExpect(status().isNoContent());
        goals().andExpect(jsonPath("$[0].reserved").value(680.0));
        // Only the Sparrate is Gespart
        dashboard().andExpect(jsonPath("$.saving.actual").value(50.0));
        // The name of the Sparrate is its own
        plannedFor("Urlaub", "2026-12", 50);
    }

    // R98: without its goal the Sparrate goes on; a goal without history is deleted, any other one hidden
    @Test
    void deletingAGoalKeepsItsSparrate() throws Exception {
        long empty = goal("Leer", "0");
        rate("Leer", 10, empty);
        mockMvc.perform(delete("/api/saving-goals/{id}", empty)).andExpect(status().isOk())
                .andExpect(jsonPath("$.freed").value(0.0));
        plannedFor("Leer", "2026-12", 10);

        long goal = goal("Urlaub", "680");
        tick(number(rate("Urlaub", 100, goal), "$.id"));
        pay(goal, "480");
        mockMvc.perform(delete("/api/saving-goals/{id}", goal)).andExpect(status().isOk())
                .andExpect(jsonPath("$.freed").value(300.0))
                .andExpect(jsonPath("$.accountName").value("Tagesgeld"));
        goals().andExpect(jsonPath("$", hasSize(0)));
        plannedFor("Urlaub", "2026-11", 100);
        plannedFor("Urlaub", "2026-12", 100);
        mockMvc.perform(get("/api/plan").param("month", "2026-12"))
                .andExpect(jsonPath("$.items[?(@.name == 'Urlaub')].savingGoalName").value(contains((Object) null)));
        mockMvc.perform(get("/api/pots/choices").param("date", "2026-11-15")).andExpect(jsonPath("$.goals", hasSize(0)));
        mockMvc.perform(get("/api/savings-plans/flow")).andExpect(jsonPath("$.accounts").value(110.0));
        // The past stays: the expense is still paid from it, the Sparrate is still Gespart
        dashboard().andExpect(jsonPath("$.expenses.fromSetAside").value(480.0))
                .andExpect(jsonPath("$.saving.actual").value(100.0));
    }

    // Decision 203: the Sparraten follow the goal to another savings account, else they go on without it
    @Test
    void aGoalMovesWithItsSparraten() throws Exception {
        long goal = goal("Urlaub", "100");
        rate("Urlaub", 50, goal);
        long second = savings("Zweitkonto");
        change(goal, "{\"name\": \"Urlaub\", \"accountId\": %d}".formatted(second)).andExpect(status().isOk())
                .andExpect(jsonPath("$.reserved").value(100.0));
        mockMvc.perform(get("/api/savings-plans/flow"))
                .andExpect(jsonPath("$.accountList[0].toAccount").value("Zweitkonto"))
                .andExpect(jsonPath("$.accountList[0].goalName").value("Urlaub"));
        change(goal, "{\"name\": \"Urlaub\", \"accountId\": %d}".formatted(giro)).andExpect(status().isOk());
        mockMvc.perform(get("/api/savings-plans/flow"))
                .andExpect(jsonPath("$.accountList[0].toAccount").value("Zweitkonto"))
                .andExpect(jsonPath("$.accountList[0].goalName").isEmpty());
    }

    // Decision 187: the coming savings plan is there at once, with its split; it leaves the goal then
    @Test
    void theComingSavingsPlanIsShownAtOnce() throws Exception {
        long depot = number(send("/api/bank-accounts", "{\"name\": \"Depot\", \"role\": \"DEPOT\"}"), "$.id");
        long etf = number(send("/api/assets", "{\"name\": \"Welt-ETF\", \"assetClass\": \"ETF\"}")
                .andExpect(status().isCreated()), "$.position.id");
        String item = rate("Urlaub", 100, goal("Urlaub", "0")).andReturn().getResponse().getContentAsString();
        String key = JsonPath.read(item, "$.itemKey");
        tick(((Number) JsonPath.read(item, "$.id")).longValue());
        String plan = """
                {"itemKey": "%s", "name": "Urlaub", "amount": %d, "rhythmUnit": "MONTH", "rhythmCount": 1,
                 "anchorDate": "2026-11-20", "accountId": %d, "depotAccountId": %d,
                 "shares": [{"assetId": %d, "amount": 60}]}""";
        send("/api/savings-plans", plan.formatted(key, 100, giro, depot, etf)).andExpect(status().is2xxSuccessful());

        mockMvc.perform(get("/api/savings-plans")).andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].startsFrom").value("2026-12"))
                .andExpect(jsonPath("$[0].depotName").value("Depot"))
                .andExpect(jsonPath("$[0].split[0].amount").value(60.0))
                .andExpect(jsonPath("$[0].nextDate").value("2026-12-20"))
                .andExpect(jsonPath("$[0].next").isEmpty())
                .andExpect(jsonPath("$[0].runs", hasSize(0)));
        // This month the money still goes to the account
        mockMvc.perform(get("/api/savings-plans/flow")).andExpect(jsonPath("$.accounts").value(100.0))
                .andExpect(jsonPath("$.plans").value(0.0)).andExpect(jsonPath("$.planList", hasSize(0)));
        mockMvc.perform(get("/api/plan").param("month", "2026-12")).andExpect(jsonPath("$.saving").value(100.0))
                .andExpect(jsonPath("$.items[0].savingGoalId").isEmpty());

        mockMvc.perform(put("/api/savings-plans/{key}", key).contentType(MediaType.APPLICATION_JSON)
                        .content(plan.formatted(key, 80, giro, depot, etf))).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].rate").value(80.0))
                .andExpect(jsonPath("$[0].startsFrom").value("2026-12"));
        plannedFor("Urlaub", "2026-11", 100);
        plannedFor("Urlaub", "2026-12", 80);

        // "Nicht mehr investieren": the Sparrate goes on without a goal
        mockMvc.perform(delete("/api/savings-plans/{key}", key).param("targetAccountId", "" + tagesgeld))
                .andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(0)));
        goals().andExpect(jsonPath("$", hasSize(1)));
        plannedFor("Urlaub", "2026-12", 80);
    }

    // R15
    @Test
    void anotherUserSeesAndChangesNothing() throws Exception {
        long goal = goal("Urlaub", "680");
        long expense = pay(goal, "480");
        mockMvc = TestUsers.mockMvcFor(context, TestUsers.create(userService, "person-h@example.test"));

        mockMvc.perform(delete("/api/saving-goals/{id}", goal)).andExpect(status().isNotFound());
        change(goal, "{\"name\": \"Meins\"}").andExpect(status().isNotFound());
        send("/api/saving-goals/preview", "{\"id\": %d, \"reserved\": 1}".formatted(goal)).andExpect(status().isNotFound());
        send("/api/saving-goals/preview", "{\"accountId\": %d}".formatted(tagesgeld)).andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/pots/choices").param("date", "2026-11-15").param("transactionId", "" + expense))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/accounts/forecast")).andExpect(jsonPath("$.accounts", hasSize(1)))
                .andExpect(jsonPath("$.accounts[0].goals", hasSize(0)));
    }

    private ResultActions rate(String name, int amount, Long goal) throws Exception {
        return send("/api/planned-items", """
                {"name": "%s", "amount": %d, "saving": true, "accountId": %d, "targetAccountId": %d, "savingGoalId": %s,
                 "rhythmUnit": "MONTH", "rhythmCount": 1, "anchorDate": "2026-11-20", "entryMode": "TICK",
                 "validFrom": "2026-11"}""".formatted(name, amount, giro, tagesgeld, goal));
    }

    private void tick(long item) throws Exception {
        send("/api/terms/paid", "{\"itemId\": %d, \"date\": \"2026-11-20\", \"bookingDate\": \"2026-11-14\"}".formatted(item))
                .andExpect(status().is2xxSuccessful());
    }

    private void left(double amount) throws Exception {
        // The month view needs a past month; the evaluation shows the current one by the same rule
        mockMvc.perform(get("/api/evaluation").param("from", "2026-11").param("to", "2026-11"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.averages.rest").value(amount));
    }

    private String reserve(String anchor) throws Exception {
        return JsonPath.read(send("/api/planned-items", """
                {"name": "Kfz-Versicherung", "amount": -600, "categoryId": %d, "rhythmUnit": "MONTH", "rhythmCount": 12,
                 "anchorDate": "%s", "entryMode": "MANUAL", "validFrom": "2026-01"}"""
                .formatted(category("Versicherungen"), anchor)).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(), "$.itemKey");
    }

    private long goal(String name, String opening) throws Exception {
        return number(send("/api/saving-goals", "{\"name\": \"%s\", \"accountId\": %d, \"reserved\": %s}"
                .formatted(name, tagesgeld, opening)).andExpect(status().isCreated()), "$.id");
    }

    private ResultActions goals() throws Exception {
        return mockMvc.perform(get("/api/saving-goals")).andExpect(status().isOk());
    }

    private ResultActions dashboard() throws Exception {
        return mockMvc.perform(get("/api/dashboard").param("month", "2026-11")).andExpect(status().isOk());
    }

    private ResultActions change(long goal, String body) throws Exception {
        return mockMvc.perform(put("/api/saving-goals/{id}", goal).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    /** Today from the everyday account; the opening of the goals is of today too. */
    private long pay(long goal, String amount) throws Exception {
        return number(book("-" + amount, "Reise", "2026-11-15", "Urlaub", ", \"savingGoalId\": " + goal), "$.id");
    }

    private ResultActions book(String amount, String text, String date, String category, String more) throws Exception {
        return send("/api/transactions", """
                {"amount": %s, "description": "%s", "date": "%s", "categoryId": %d, "accountId": %d%s}"""
                .formatted(amount, text, date, category(category), giro, more)).andExpect(status().isCreated());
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
