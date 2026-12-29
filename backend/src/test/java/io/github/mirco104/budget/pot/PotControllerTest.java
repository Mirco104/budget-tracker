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

/** Section 30: saving goals with their Sparrate, what they and reserves pay, where the money lies and bringing it back. */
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

    @Autowired
    private io.github.mirco104.budget.closing.LeftoverMoveRepository leftoverMoveRepository;

    @BeforeEach
    void signIn() throws Exception {
        user = TestUsers.create(userService, "person-g@example.test");
        mockMvc = TestUsers.mockMvcFor(context, user);
        giro = number(mockMvc.perform(get("/api/bank-accounts")), "$[0].id");
        tagesgeld = number(send("/api/bank-accounts", "{\"name\": \"Tagesgeld\", \"role\": \"SAVINGS\"}"), "$.id");
    }

    // R87: goal and Sparrate in one; the day 20 is still to come, so it counts from this month
    @Test
    void aGoalWithItsSparrate() throws Exception {
        long goal = number(send("/api/saving-goals", """
                {"name": "Urlaub", "targetAmount": 1000, "targetDate": "2027-01-31", "accountId": %d, "opening": 100,
                 "rate": {"amount": 100, "day": 20, "fromAccountId": %d}}""".formatted(tagesgeld, giro))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.saved").value(100.0))
                .andExpect(jsonPath("$.rate.amount").value(100.0))
                .andExpect(jsonPath("$.rate.monthly").value(100.0))
                .andExpect(jsonPath("$.rate.day").value(20))
                .andExpect(jsonPath("$.rate.editable").value(true))
                .andExpect(jsonPath("$.rate.changesFrom").isEmpty())
                .andExpect(jsonPath("$.rateFrom").isEmpty())
                // 900 in two months are 450 each; with 100 a month it takes nine, the open one of this month included
                .andExpect(jsonPath("$.neededMonthly").value(450.0))
                .andExpect(jsonPath("$.reachedMonth").value("2027-07"))
                .andExpect(jsonPath("$.reached").value(false)), "$.id");
        mockMvc.perform(get("/api/savings-plans/flow"))
                .andExpect(jsonPath("$.rate").value(100.0))
                .andExpect(jsonPath("$.goals").value(100.0))
                .andExpect(jsonPath("$.goalList[0].id").value(goal))
                .andExpect(jsonPath("$.goalList[0].monthly").value(100.0));

        // The term of the month brings its money once; another amount waits for the next month then (R80)
        int item = JsonPath.read(goals().andReturn().getResponse().getContentAsString(), "$[0].rate.itemId");
        send("/api/terms/paid", "{\"itemId\": %d, \"date\": \"2026-11-20\", \"bookingDate\": \"2026-11-14\"}".formatted(item))
                .andExpect(status().is2xxSuccessful())
                .andExpect(jsonPath("$.purpose.name").value("Urlaub"));
        goals().andExpect(jsonPath("$[0].saved").value(200.0));
        change(goal, """
                {"name": "Reise", "accountId": %d, "rate": {"amount": 150, "day": 20, "fromAccountId": %d}}"""
                .formatted(tagesgeld, giro))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rateFrom").value("2026-12"));
        goals().andExpect(jsonPath("$[0].saved").value(200.0))
                .andExpect(jsonPath("$[0].name").value("Reise"))
                .andExpect(jsonPath("$[0].rate.amount").value(150.0))
                .andExpect(jsonPath("$[0].rate.monthly").value(100.0))
                .andExpect(jsonPath("$[0].rate.changesFrom").value("2026-12"))
                .andExpect(jsonPath("$[0].rate.investedFrom").isEmpty());
        mockMvc.perform(get("/api/plan").param("month", "2026-12")).andExpect(jsonPath("$.saving").value(150.0));
        mockMvc.perform(get("/api/saving-goals/{id}/history", goal))
                .andExpect(jsonPath("$[*].kind").value(contains("OPENING", "RATE")));

        // Without a Sparrate from next month on; the stand stays
        change(goal, "{\"name\": \"Reise\", \"accountId\": %d}".formatted(tagesgeld)).andExpect(status().isOk())
                .andExpect(jsonPath("$.saved").value(200.0));
        mockMvc.perform(get("/api/plan").param("month", "2026-12")).andExpect(jsonPath("$.saving").value(0.0));
    }

    // Decision 179: after its last month a Sparrate is gone from the goal; a new one, with the same or another amount, counts
    // from the next free month and never twice in the month that had its term
    @Test
    void anEndedSparrateIsGoneAndANewOneContinuesAfterIt() throws Exception {
        for (int amount : new int[] {100, 120}) {
            String name = "Ziel " + amount;
            String body = "{\"name\": \"%s\", \"targetAmount\": 1000, \"accountId\": %d, \"rate\": %s}";
            String rate = "{\"amount\": %d, \"day\": 20, \"fromAccountId\": " + giro + "}";
            String created = send("/api/saving-goals", body.formatted(name, tagesgeld, rate.formatted(100)))
                    .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
            long goal = ((Number) JsonPath.read(created, "$.id")).longValue();
            send("/api/terms/paid", "{\"itemId\": %d, \"date\": \"2026-11-20\", \"bookingDate\": \"2026-11-14\"}"
                    .formatted((int) JsonPath.read(created, "$.rate.itemId"))).andExpect(status().is2xxSuccessful());

            change(goal, body.formatted(name, tagesgeld, "null")).andExpect(status().isOk())
                    .andExpect(jsonPath("$.rate").isEmpty())
                    .andExpect(jsonPath("$.reachedMonth").isEmpty())
                    .andExpect(jsonPath("$.saved").value(100.0));
            plannedFor(name, "2026-11", 100.0);
            plannedFor(name, "2026-12");

            change(goal, body.formatted(name, tagesgeld, rate.formatted(amount))).andExpect(status().isOk())
                    .andExpect(jsonPath("$.rate.amount").value((double) amount))
                    .andExpect(jsonPath("$.rate.editable").value(true))
                    .andExpect(jsonPath("$.rateFrom").value("2026-12"));
            plannedFor(name, "2026-11", 100.0);
            plannedFor(name, "2026-12", amount);
            plannedFor(name, "2027-06", amount);

            // Ended before it began and started once more
            change(goal, body.formatted(name, tagesgeld, "null")).andExpect(jsonPath("$.rate").isEmpty());
            change(goal, body.formatted(name, tagesgeld, rate.formatted(90))).andExpect(status().isOk());
            plannedFor(name, "2026-11", 100.0);
            plannedFor(name, "2026-12", 90);
        }
    }

    // An end set in the plan: the Sparrate goes on until then, another amount takes the end away
    @Test
    void aSparrateThatEndsLaterGoesOnWhenItIsChanged() throws Exception {
        long goal = number(send("/api/saving-goals", """
                {"name": "Urlaub", "targetAmount": 1000, "accountId": %d,
                 "rate": {"amount": 100, "day": 20, "fromAccountId": %d}}""".formatted(tagesgeld, giro)), "$.id");
        int item = JsonPath.read(goals().andReturn().getResponse().getContentAsString(), "$[0].rate.itemId");
        mockMvc.perform(delete("/api/planned-items/{id}", item).param("from", "2027-02"))
                .andExpect(status().is2xxSuccessful());
        // Three months bring 300 of 1,000; with 200 the open one of November and four more
        goals().andExpect(jsonPath("$[0].rate.amount").value(100.0)).andExpect(jsonPath("$[0].reachedMonth").isEmpty());
        change(goal, """
                {"name": "Urlaub", "targetAmount": 1000, "accountId": %d,
                 "rate": {"amount": 200, "day": 20, "fromAccountId": %d}}""".formatted(tagesgeld, giro))
                .andExpect(status().isOk()).andExpect(jsonPath("$.reachedMonth").value("2027-03"));
        plannedFor("Urlaub", "2027-06", 200);
    }

    private void plannedFor(String name, String month, double... amounts) throws Exception {
        String plan = mockMvc.perform(get("/api/plan").param("month", month)).andReturn().getResponse().getContentAsString();
        java.util.List<Double> found = JsonPath.read(plan, "$.items[?(@.name == '" + name + "')].amount");
        org.assertj.core.api.Assertions.assertThat(found.stream().map(Math::abs).toList())
                .isEqualTo(java.util.Arrays.stream(amounts).boxed().toList());
    }

    // Decision 183: a month in the far future says nothing
    @Test
    void aGoalThatIsNeverReachedHasNoMonth() throws Exception {
        send("/api/saving-goals", """
                {"name": "Insel", "targetAmount": 9999999999, "accountId": %d, "opening": 500,
                 "rate": {"amount": 0.01, "day": 20, "fromAccountId": %d}}""".formatted(tagesgeld, giro))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.reachedMonth").isEmpty());
    }

    // R87: with a Sparrate the money lies on another savings account or not in the app
    @Test
    void aSparrateNeedsAnotherSavingsAccount() throws Exception {
        send("/api/saving-goals", """
                {"name": "Urlaub", "accountId": %d, "rate": {"amount": 100, "day": 1, "fromAccountId": %d}}"""
                .formatted(giro, giro))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("accountId"));
        send("/api/saving-goals", "{\"name\": \"Urlaub\", \"accountId\": %d}".formatted(giro))
                .andExpect(status().isCreated());
        // November has no 31st, so the last day counts
        send("/api/saving-goals", "{\"name\": \"Auto\", \"rate\": {\"amount\": 100, \"day\": 31}}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.rate.day").value(31))
                .andExpect(jsonPath("$.rate.monthly").value(100.0));
    }

    // R87: every Sparrate of the plan that is not invested gets a goal with its name; one that is not monthly is changed
    // in the plan only, so the goal without a rate leaves it as it is
    @Test
    void aSparrateOfThePlanGetsItsGoalAndStaysWhenItIsNotEditable() throws Exception {
        send("/api/planned-items", """
                {"name": "Notgroschen", "amount": 60, "saving": true, "accountId": %d, "targetAccountId": %d,
                 "rhythmUnit": "MONTH", "rhythmCount": 3, "anchorDate": "2026-11-20", "validFrom": "2026-11"}"""
                .formatted(giro, tagesgeld))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.savingGoalName").value("Notgroschen"));
        long goal = number(goals().andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].accountId").value(tagesgeld))
                .andExpect(jsonPath("$[0].targetAmount").isEmpty())
                .andExpect(jsonPath("$[0].rate.editable").value(false)), "$[0].id");

        change(goal, "{\"name\": \"Notgroschen\", \"targetAmount\": 500, \"accountId\": %d, \"rate\": null}"
                .formatted(tagesgeld))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.targetAmount").value(500.0))
                .andExpect(jsonPath("$.rate.amount").value(60.0))
                .andExpect(jsonPath("$.rate.monthly").value(20.0));
        mockMvc.perform(get("/api/plan").param("month", "2026-12")).andExpect(jsonPath("$.saving").value(20.0));
    }

    // R80, R87: a Sparrate that is invested from next month on names that month and leaves its goal then
    @Test
    void aSparrateThatIsInvestedLater() throws Exception {
        long depot = number(send("/api/bank-accounts", "{\"name\": \"Depot\", \"role\": \"DEPOT\"}"), "$.id");
        long goal = number(send("/api/saving-goals", """
                {"name": "Urlaub", "accountId": %d, "rate": {"amount": 100, "day": 15, "fromAccountId": %d}}"""
                .formatted(tagesgeld, giro)), "$.id");
        String key = JsonPath.read(goals().andReturn().getResponse().getContentAsString(), "$[0].rate.itemKey");
        send("/api/savings-plans", """
                {"itemKey": "%s", "name": "Urlaub", "amount": 100, "rhythmUnit": "MONTH", "rhythmCount": 1,
                 "anchorDate": "2026-11-15", "accountId": %d, "depotAccountId": %d, "shares": []}"""
                .formatted(key, giro, depot)).andExpect(status().is2xxSuccessful());

        goals().andExpect(jsonPath("$[0].rate.investedFrom").value("2026-12"))
                .andExpect(jsonPath("$[0].rate.editable").value(false));
        change(goal, "{\"name\": \"Urlaub\", \"accountId\": %d, \"rate\": null}".formatted(tagesgeld))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/plan").param("month", "2026-12"))
                .andExpect(jsonPath("$.saving").value(100.0))
                .andExpect(jsonPath("$.items[0].savingGoalId").isEmpty());
    }

    // Decision 187: the coming savings plan is there at once, with its split; "Ändern" and "Nur zur Seite legen" work on it
    @Test
    void theComingSavingsPlanIsShownAtOnce() throws Exception {
        long depot = number(send("/api/bank-accounts", "{\"name\": \"Depot\", \"role\": \"DEPOT\"}"), "$.id");
        long etf = number(send("/api/assets", "{\"name\": \"Welt-ETF\", \"assetClass\": \"ETF\"}")
                .andExpect(status().isCreated()), "$.position.id");
        send("/api/saving-goals", """
                {"name": "Urlaub", "targetAmount": 1000, "accountId": %d,
                 "rate": {"amount": 100, "day": 20, "fromAccountId": %d}}""".formatted(tagesgeld, giro));
        String rate = goals().andReturn().getResponse().getContentAsString();
        String key = JsonPath.read(rate, "$[0].rate.itemKey");
        send("/api/terms/paid", "{\"itemId\": %d, \"date\": \"2026-11-20\", \"bookingDate\": \"2026-11-14\"}"
                .formatted((int) JsonPath.read(rate, "$[0].rate.itemId"))).andExpect(status().is2xxSuccessful());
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
        // This month the money is still for the goal, and the goal is not reached with a rate that leaves it
        mockMvc.perform(get("/api/savings-plans/flow")).andExpect(jsonPath("$.goals").value(100.0))
                .andExpect(jsonPath("$.plans").value(0.0)).andExpect(jsonPath("$.planList", hasSize(0)));
        goals().andExpect(jsonPath("$[0].reachedMonth").isEmpty());

        mockMvc.perform(put("/api/savings-plans/{key}", key).contentType(MediaType.APPLICATION_JSON)
                        .content(plan.formatted(key, 80, giro, depot, etf))).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].rate").value(80.0))
                .andExpect(jsonPath("$[0].startsFrom").value("2026-12"));
        plannedFor("Urlaub", "2026-11", 100);
        plannedFor("Urlaub", "2026-12", 80);

        mockMvc.perform(delete("/api/savings-plans/{key}", key).param("targetAccountId", "" + tagesgeld))
                .andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(0)));
        goals().andExpect(jsonPath("$", hasSize(1))).andExpect(jsonPath("$[0].rate.investedFrom").isEmpty())
                .andExpect(jsonPath("$[0].rate.amount").value(80.0));
    }

    // Decision 188: a rate booked for a later day of the month still counts for the month the goal is reached in
    @Test
    void aRateBookedForALaterDayCountsForReached() throws Exception {
        send("/api/saving-goals", """
                {"name": "Urlaub", "targetAmount": 300, "accountId": %d,
                 "rate": {"amount": 100, "day": 20, "fromAccountId": %d}}""".formatted(tagesgeld, giro))
                .andExpect(jsonPath("$.reachedMonth").value("2027-01"));
        int item = JsonPath.read(goals().andReturn().getResponse().getContentAsString(), "$[0].rate.itemId");
        send("/api/terms/paid", "{\"itemId\": %d, \"date\": \"2026-11-20\", \"bookingDate\": \"2026-11-20\"}"
                .formatted(item)).andExpect(status().is2xxSuccessful());
        goals().andExpect(jsonPath("$[0].saved").value(0.0)).andExpect(jsonPath("$[0].reachedMonth").value("2027-01"));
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

    // Decision 186: the assigned leftover still lies on the everyday account until it is moved to the one of the goal
    @Test
    void anAssignedLeftoverAsksForItsTransfer() throws Exception {
        long goal = goal("Urlaub", "0");
        book("900", "Gehalt", "2026-10-01", "Gehalt/Lohn (netto)", "");
        book("300", "Gehalt", "2026-09-01", "Gehalt/Lohn (netto)", "");
        assignLeftover("2026-10", goal);
        move(900.0).andExpect(jsonPath("$[0].name").value("Tagesgeld"))
                .andExpect(jsonPath("$[0].toMove.fromAccountId").value(giro))
                .andExpect(jsonPath("$[0].toMove.fromAccountName").value("Girokonto"))
                .andExpect(jsonPath("$[0].missing").value(900.0));
        assignLeftover("2026-09", goal);
        move(1200.0);

        // By hand: another sum is something else, the open one settles it; without the transfer it is open again
        out("900");
        move(1200.0);
        long moved = out("1200");
        move(null);
        // The same leftover assigned once more is still moved
        assignLeftover("2026-10", goal);
        move(null);
        mockMvc.perform(delete("/api/transactions/{id}", moved)).andExpect(status().isNoContent());
        move(1200.0);

        // Undone nothing is to be moved for it
        mockMvc.perform(delete("/api/month-closings/2026-09")).andExpect(status().is2xxSuccessful());
        move(900.0);
        answerMove("TRANSFER").andExpect(status().isOk()).andExpect(jsonPath("$[0].toMove").isEmpty());
        answerMove("TRANSFER").andExpect(status().isBadRequest());
        // No Sparen and for nothing: the goal does not count it twice
        goals().andExpect(jsonPath("$[0].saved").value(900.0));
        dashboard().andExpect(jsonPath("$.saving.actual").value(0.0));

        assignLeftover("2026-09", goal);
        move(300.0);
        answerMove("KEEP").andExpect(status().isOk());
        move(null);
    }

    // Decision 186: the page always undoes before it assigns again; what was moved for the month is still there
    @Test
    void aMovedLeftoverIsNotAskedForAgainAfterUndo() throws Exception {
        book("900", "Gehalt", "2026-10-01", "Gehalt/Lohn (netto)", "");
        long a = goal("Urlaub", "0");
        long b = goal("Rad", "0");
        for (String how : new String[] {"TRANSFER", "KEEP", "HAND"}) {
            assignLeftover("2026-10", a);
            move(900.0);
            if (how.equals("HAND")) {
                out("900");
            } else {
                answerMove(how).andExpect(status().isOk());
            }
            for (long goal : new long[] {b, a}) {
                undo("2026-10");
                assignLeftover("2026-10", goal);
                move(null);
                answerMove("TRANSFER").andExpect(status().isBadRequest());
            }
            undo("2026-10");
            forgetMoves();
        }
    }

    @Test
    void aTransferDeletedAfterUndoAsksAgain() throws Exception {
        book("900", "Gehalt", "2026-10-01", "Gehalt/Lohn (netto)", "");
        long goal = goal("Urlaub", "0");
        assignLeftover("2026-10", goal);
        long moved = out("900");
        undo("2026-10");
        mockMvc.perform(delete("/api/transactions/{id}", moved)).andExpect(status().isNoContent());
        assignLeftover("2026-10", goal);
        move(900.0);
    }

    // The next goal lies elsewhere: the money is to be moved from where it is now, also back to the everyday account
    @Test
    void aMovedLeftoverIsMovedOnFromWhereItIs() throws Exception {
        book("900", "Gehalt", "2026-10-01", "Gehalt/Lohn (netto)", "");
        long second = savings("Zweitkonto");
        assignLeftover("2026-10", goal("Urlaub", "0"));
        answerMove("TRANSFER").andExpect(status().isOk());
        undo("2026-10");
        long other = number(send("/api/saving-goals", "{\"name\": \"Rad\", \"accountId\": %d}".formatted(second)), "$.id");
        assignLeftover("2026-10", other);
        toMove("Zweitkonto", "Tagesgeld", 900.0);
        long on = number(send("/api/transactions", """
                {"amount": -900, "description": "Weiter", "date": "2026-11-15", "transfer": true, "accountId": %d,
                 "targetAccountId": %d}""".formatted(tagesgeld, second)).andExpect(status().isCreated()), "$.id");
        toMove("Zweitkonto", null, null);
        mockMvc.perform(delete("/api/transactions/{id}", on)).andExpect(status().isNoContent());
        toMove("Zweitkonto", "Tagesgeld", 900.0);

        undo("2026-10");
        long home = number(send("/api/saving-goals", "{\"name\": \"Hier\", \"accountId\": %d}".formatted(giro)), "$.id");
        assignLeftover("2026-10", home);
        toMove("Girokonto", "Tagesgeld", 900.0);
        send("/api/pots/refunds", "{\"accountId\": %d, \"action\": \"TRANSFER\", \"kind\": \"LEFTOVER\"}".formatted(giro))
                .andExpect(status().isOk());
        toMove("Girokonto", null, null);
    }

    // Another amount after an expense added later: only what is missing
    @Test
    void aChangedLeftoverAsksForTheDifference() throws Exception {
        book("900", "Gehalt", "2026-10-01", "Gehalt/Lohn (netto)", "");
        long goal = goal("Urlaub", "0");
        assignLeftover("2026-10", goal);
        answerMove("TRANSFER").andExpect(status().isOk());
        undo("2026-10");
        book("100", "Bonus", "2026-10-20", "Gehalt/Lohn (netto)", "");
        assignLeftover("2026-10", goal);
        move(100.0);
        answerMove("TRANSFER").andExpect(status().isOk());
        move(null);
        undo("2026-10");
        book("-300", "Einkauf", "2026-10-21", "Lebensmittel", "");
        assignLeftover("2026-10", goal);
        move(null);
    }

    // The same without undoing the closing first: more is there than needed now, then too little
    @Test
    void aSmallerLeftoverAssignedAgainAsksForNothing() throws Exception {
        book("1000", "Gehalt", "2026-10-01", "Gehalt/Lohn (netto)", "");
        long goal = goal("Urlaub", "0");
        assignLeftover("2026-10", goal);
        answerMove("TRANSFER").andExpect(status().isOk());
        book("-100", "Einkauf", "2026-10-20", "Lebensmittel", "");
        assignLeftover("2026-10", goal);
        move(null);
        book("200", "Bonus", "2026-10-21", "Gehalt/Lohn (netto)", "");
        assignLeftover("2026-10", goal);
        move(100.0);
        answerMove("KEEP").andExpect(status().isOk());
        move(null);
    }

    // The goal takes its money along: another account of the goal asks for nothing that was moved
    @Test
    void aMovedLeftoverGoesWithItsGoal() throws Exception {
        book("900", "Gehalt", "2026-10-01", "Gehalt/Lohn (netto)", "");
        long goal = goal("Urlaub", "0");
        assignLeftover("2026-10", goal);
        answerMove("TRANSFER").andExpect(status().isOk());
        long second = savings("Zweitkonto");
        change(goal, "{\"name\": \"Urlaub\", \"accountId\": %d}".formatted(second)).andExpect(status().isOk());
        toMove("Zweitkonto", null, null);
        change(goal, "{\"name\": \"Urlaub\"}").andExpect(status().isOk());
        change(goal, "{\"name\": \"Urlaub\", \"accountId\": %d}".formatted(tagesgeld)).andExpect(status().isOk());
        move(null);
        // A merged account hands over what was moved to it
        send("/api/bank-accounts/" + tagesgeld + "/merge", "{\"targetId\": %d}".formatted(second))
                .andExpect(status().is2xxSuccessful());
        toMove("Zweitkonto", null, null);
        undo("2026-10");
        assignLeftover("2026-10", goal);
        toMove("Zweitkonto", null, null);
    }

    private void undo(String month) throws Exception {
        mockMvc.perform(delete("/api/month-closings/{month}", month)).andExpect(status().isNoContent());
    }

    private void forgetMoves() {
        leftoverMoveRepository.deleteByOwner(user);
    }

    private void toMove(String account, String from, Double amount) throws Exception {
        String accounts = mockMvc.perform(get("/api/pots/accounts")).andReturn().getResponse().getContentAsString();
        String path = "$[?(@.name == '" + account + "')].toMove";
        org.assertj.core.api.Assertions.assertThat(JsonPath.<java.util.List<Object>>read(accounts, path + ".amount"))
                .isEqualTo(amount == null ? java.util.List.of() : java.util.List.of(amount));
        org.assertj.core.api.Assertions.assertThat(JsonPath.<java.util.List<Object>>read(accounts, path + ".fromAccountName"))
                .isEqualTo(from == null ? java.util.List.of() : java.util.List.of(from));
    }

    @Test
    void aLeftoverOnTheSameOrNoAccountAsksForNothing() throws Exception {
        book("900", "Gehalt", "2026-10-01", "Gehalt/Lohn (netto)", "");
        long goal = number(send("/api/saving-goals", "{\"name\": \"Urlaub\", \"accountId\": %d}".formatted(giro)), "$.id");
        assignLeftover("2026-10", goal);
        move(null);
        change(goal, "{\"name\": \"Urlaub\"}").andExpect(status().isOk());
        mockMvc.perform(get("/api/pots/accounts")).andExpect(jsonPath("$", hasSize(0)));
        long other = number(send("/api/saving-goals", "{\"name\": \"Rad\", \"accountId\": %d}".formatted(tagesgeld)), "$.id");
        assignLeftover("2026-10", other);
        move(900.0);
        // The money of a deleted goal is free, wherever it lies
        mockMvc.perform(delete("/api/saving-goals/{id}", other)).andExpect(status().isOk());
        mockMvc.perform(get("/api/pots/accounts")).andExpect(jsonPath("$", hasSize(0)));
    }

    private void assignLeftover(String month, long goal) throws Exception {
        send("/api/month-closings/" + month, "{\"savingGoalId\": %d}".formatted(goal)).andExpect(status().isOk());
    }

    private ResultActions answerMove(String action) throws Exception {
        return send("/api/pots/refunds", "{\"accountId\": %d, \"action\": \"%s\", \"kind\": \"LEFTOVER\"}"
                .formatted(tagesgeld, action));
    }

    private ResultActions move(Double amount) throws Exception {
        ResultActions result = mockMvc.perform(get("/api/pots/accounts")).andExpect(status().isOk());
        return amount == null ? result.andExpect(jsonPath("$[0].toMove").isEmpty())
                : result.andExpect(jsonPath("$[0].toMove.amount").value(amount));
    }

    private long out(String amount) throws Exception {
        return number(send("/api/transactions", """
                {"amount": %s, "description": "Umbuchung", "date": "2026-11-15", "transfer": true, "accountId": %d,
                 "targetAccountId": %d}""".formatted("-" + amount, giro, tagesgeld)).andExpect(status().isCreated()), "$.id");
    }

    // Decision 190: the plan of the page is only for goals still there; what was booked for a deleted one stays Gespart
    @Test
    void theFlowLeavesOutADeletedGoal() throws Exception {
        String created = send("/api/saving-goals", """
                {"name": "Urlaub", "accountId": %d, "rate": {"amount": 100, "day": 20, "fromAccountId": %d}}"""
                .formatted(tagesgeld, giro)).andReturn().getResponse().getContentAsString();
        send("/api/terms/paid", "{\"itemId\": %d, \"date\": \"2026-11-20\", \"bookingDate\": \"2026-11-14\"}"
                .formatted((int) JsonPath.read(created, "$.rate.itemId"))).andExpect(status().is2xxSuccessful());
        mockMvc.perform(delete("/api/saving-goals/{id}", (int) JsonPath.read(created, "$.id"))).andExpect(status().isOk());
        mockMvc.perform(get("/api/savings-plans/flow")).andExpect(jsonPath("$.goals").value(0.0))
                .andExpect(jsonPath("$.rate").value(0.0)).andExpect(jsonPath("$.goalList", hasSize(0)));
        dashboard().andExpect(jsonPath("$.saving.actual").value(100.0));
    }

    // R88: "Stand ändern" stores the difference, so an expense deleted later gives its money back
    @Test
    void theStandIsChangedByTheDifference() throws Exception {
        long goal = goal("Urlaub", "100");
        mockMvc.perform(put("/api/saving-goals/{id}/stand", goal).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\": 680}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.saved").value(680.0));
        long expense = pay(goal, "480");
        goals().andExpect(jsonPath("$[0].saved").value(200.0));
        mockMvc.perform(delete("/api/transactions/{id}", expense)).andExpect(status().isNoContent());
        goals().andExpect(jsonPath("$[0].saved").value(680.0));
        // Neither the opening nor a change by hand is Gespart
        dashboard().andExpect(jsonPath("$.saving.actual").value(0.0));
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
        goals().andExpect(jsonPath("$[0].saved").value(500.0));
    }

    // R94, R95: where the money lies; the transfer back settles the hint, without it the hint is there again
    @Test
    void theRefundHint() throws Exception {
        long goal = goal("Urlaub", "680");
        pay(goal, "480");
        refund(480.0).andExpect(jsonPath("$[0].refund.toAccountId").value(giro))
                .andExpect(jsonPath("$[0].parts[0].amount").value(200.0));

        // Another sum is something else
        transfer("200");
        refund(480.0);
        long back = transfer("480");
        refund(null);
        mockMvc.perform(delete("/api/transactions/{id}", back)).andExpect(status().isNoContent());
        refund(480.0);

        answerRefund(true).andExpect(status().isOk()).andExpect(jsonPath("$[0].refund").isEmpty());
        dashboard().andExpect(jsonPath("$.saving.actual").value(0.0));
        goals().andExpect(jsonPath("$[0].saved").value(200.0));
        answerRefund(false).andExpect(status().isBadRequest());

        long small = pay(goal, "50");
        answerRefund(false).andExpect(status().isOk()).andExpect(jsonPath("$[0].refund").isEmpty());
        // Paid from something else and from the goal again it is a new question
        for (String more : new String[] {"", ", \"savingGoalId\": " + goal}) {
            mockMvc.perform(put("/api/transactions/{id}", small).contentType(MediaType.APPLICATION_JSON).content("""
                    {"amount": -50, "description": "Reise", "date": "2026-11-15", "categoryId": %d, "accountId": %d%s}"""
                    .formatted(category("Urlaub"), giro, more))).andExpect(status().isOk());
        }
        refund(50.0);
    }

    // Decision 182: the money for a paid expense still lies where the goal was then
    @Test
    void theRefundHintStaysWhereTheMoneyWasWhenTheGoalMoves() throws Exception {
        long goal = goal("Urlaub", "680");
        pay(goal, "480");
        long second = savings("Zweitkonto");
        change(goal, "{\"name\": \"Urlaub\", \"accountId\": %d}".formatted(second)).andExpect(status().isOk());
        // Paid after the move, and moved once more: each from the account of its day
        pay(goal, "50");
        long third = savings("Drittkonto");
        change(goal, "{\"name\": \"Urlaub\", \"accountId\": %d}".formatted(third)).andExpect(status().isOk());
        refunds("Tagesgeld", 480.0);
        refunds("Zweitkonto", 50.0);
        refunds("Drittkonto");

        // A merged account hands the hint over, a deleted one takes it with it
        send("/api/bank-accounts/" + tagesgeld + "/merge", "{\"targetId\": %d}".formatted(third))
                .andExpect(status().is2xxSuccessful());
        refunds("Drittkonto", 480.0);
        mockMvc.perform(delete("/api/bank-accounts/{id}", second)).andExpect(status().isNoContent());
        refunds("Drittkonto", 480.0);
        send("/api/pots/refunds", "{\"fromAccountId\": %d, \"toAccountId\": %d, \"book\": true}".formatted(third, giro))
                .andExpect(status().isOk());
        refunds("Drittkonto");
    }

    @Test
    void theRefundHintOfAReserveStaysToo() throws Exception {
        String key = reserve("2026-11-20");
        String plan = mockMvc.perform(get("/api/plan").param("month", "2026-11")).andReturn().getResponse().getContentAsString();
        int item = JsonPath.<java.util.List<Integer>>read(plan, "$.items[?(@.itemKey == '" + key + "')].id").get(0);
        String on = "{\"mode\": \"ACCOUNT\", \"accountId\": %d}";
        mockMvc.perform(put("/api/planned-items/{id}/reserve-account", item).contentType(MediaType.APPLICATION_JSON)
                .content(on.formatted(tagesgeld))).andExpect(status().isOk());
        book("-300", "Werkstatt", "2026-11-15", "Versicherungen", ", \"reserveItemKey\": \"" + key + "\"");
        refunds("Tagesgeld", 300.0);
        mockMvc.perform(put("/api/planned-items/{id}/reserve-account", item).contentType(MediaType.APPLICATION_JSON)
                .content(on.formatted(savings("Zweitkonto")))).andExpect(status().isOk());
        refunds("Tagesgeld", 300.0);
        refunds("Zweitkonto");
    }

    private long savings(String name) throws Exception {
        return number(send("/api/bank-accounts", "{\"name\": \"%s\", \"role\": \"SAVINGS\"}".formatted(name)), "$.id");
    }

    private void refunds(String account, Double... amounts) throws Exception {
        String accounts = mockMvc.perform(get("/api/pots/accounts")).andReturn().getResponse().getContentAsString();
        java.util.List<Double> found = JsonPath.read(accounts, "$[?(@.name == '" + account + "')].refund.amount");
        org.assertj.core.api.Assertions.assertThat(found).as(account).containsExactly(amounts);
    }

    // R96: a goal without history is deleted, any other one hidden with its money free again
    @Test
    void deletingAGoal() throws Exception {
        long empty = number(send("/api/saving-goals", "{\"name\": \"Leer\", \"rate\": {\"amount\": 10, \"day\": 1}}"), "$.id");
        mockMvc.perform(delete("/api/saving-goals/{id}", empty)).andExpect(status().isOk())
                .andExpect(jsonPath("$.freed").value(0.0));
        mockMvc.perform(get("/api/plan").param("month", "2026-12")).andExpect(jsonPath("$.items", hasSize(0)));

        long goal = goal("Urlaub", "680");
        pay(goal, "480");
        mockMvc.perform(delete("/api/saving-goals/{id}", goal)).andExpect(status().isOk())
                .andExpect(jsonPath("$.freed").value(200.0))
                .andExpect(jsonPath("$.accountName").value("Tagesgeld"));
        goals().andExpect(jsonPath("$", hasSize(0)));
        mockMvc.perform(get("/api/pots/choices").param("date", "2026-11-15")).andExpect(jsonPath("$.goals", hasSize(0)));
        mockMvc.perform(get("/api/saving-goals/{id}/history", goal)).andExpect(status().isNotFound());
        // The past stays: the expense is still paid from it
        dashboard().andExpect(jsonPath("$.expenses.fromSetAside").value(480.0));
    }

    // R15
    @Test
    void anotherUserSeesAndChangesNothing() throws Exception {
        long goal = goal("Urlaub", "680");
        long expense = pay(goal, "480");
        mockMvc = TestUsers.mockMvcFor(context, TestUsers.create(userService, "person-h@example.test"));

        mockMvc.perform(get("/api/saving-goals/{id}/history", goal)).andExpect(status().isNotFound());
        mockMvc.perform(delete("/api/saving-goals/{id}", goal)).andExpect(status().isNotFound());
        change(goal, "{\"name\": \"Meins\"}").andExpect(status().isNotFound());
        mockMvc.perform(put("/api/saving-goals/{id}/stand", goal).contentType(MediaType.APPLICATION_JSON)
                .content("{\"amount\": 1}")).andExpect(status().isNotFound());
        mockMvc.perform(get("/api/pots/choices").param("date", "2026-11-15").param("transactionId", "" + expense))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/pots/accounts")).andExpect(jsonPath("$", hasSize(0)));
        answerRefund(true).andExpect(status().isBadRequest());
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
        return number(send("/api/saving-goals", "{\"name\": \"%s\", \"accountId\": %d, \"opening\": %s}"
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

    private ResultActions answerRefund(boolean book) throws Exception {
        return send("/api/pots/refunds", "{\"fromAccountId\": %d, \"toAccountId\": %d, \"book\": %b}"
                .formatted(tagesgeld, giro, book));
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

    private long transfer(String amount) throws Exception {
        return number(send("/api/transactions", """
                {"amount": %s, "description": "Umbuchung", "date": "2026-11-15", "transfer": true, "accountId": %d,
                 "targetAccountId": %d}""".formatted(amount, tagesgeld, giro)).andExpect(status().isCreated()), "$.id");
    }

    private ResultActions refund(Double amount) throws Exception {
        ResultActions result = mockMvc.perform(get("/api/pots/accounts")).andExpect(status().isOk());
        return amount == null ? result.andExpect(jsonPath("$[0].refund").isEmpty())
                : result.andExpect(jsonPath("$[0].refund.amount").value(amount));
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
