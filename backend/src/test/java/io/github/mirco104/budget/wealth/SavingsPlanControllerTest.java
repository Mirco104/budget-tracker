package io.github.mirco104.budget.wealth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import io.github.mirco104.budget.TestUsers;
import io.github.mirco104.budget.user.User;
import io.github.mirco104.budget.user.UserService;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

/**
 * AP 39f: a savings plan with its split, confirmed and skipped runs (R65, F5) and the one-time investment; the depot of
 * a saving item (R69) and the flow of the Sparrate.
 */
@SpringBootTest
@Transactional
class SavingsPlanControllerTest {

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private UserService userService;

    @Autowired
    private Clock clock;

    private MockMvc mockMvc;
    private YearMonth month;
    private long etf;
    private long bond;
    private String itemKey;
    private long depot;

    private long id(String json, String path) {
        return ((Number) JsonPath.read(json, path)).longValue();
    }

    private String body(org.springframework.test.web.servlet.RequestBuilder request) throws Exception {
        return mockMvc.perform(request).andReturn().getResponse().getContentAsString();
    }

    @BeforeEach
    void setUp() throws Exception {
        User user = TestUsers.create(userService, "person-u@example.test");
        // Runs are confirmed only with TRADES (R79)
        user.changeWealthLevel(io.github.mirco104.budget.user.WealthLevel.TRADES);
        mockMvc = TestUsers.mockMvcFor(context, user);
        month = YearMonth.from(LocalDate.now(clock));
        depot = id(body(post("/api/bank-accounts").contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\": \"Depot A\", \"role\": \"DEPOT\"}")), "$.id");
        etf = id(body(post("/api/assets").contentType(MediaType.APPLICATION_JSON).content(
                "{\"name\": \"Welt-ETF\", \"isin\": \"IE00B4L5Y983\", \"assetClass\": \"ETF\", \"sri\": 4, \"depotAccountId\": %d, \"openingUnits\": 1, \"openingPrice\": 100, \"openingDate\": \"%s\"}"
                        .formatted(depot, month.minusMonths(3).atDay(1)))), "$.position.id");
        bond = id(body(post("/api/assets").contentType(MediaType.APPLICATION_JSON).content(
                "{\"name\": \"Anleihe-ETF\", \"isin\": \"IE00B3F81R35\", \"assetClass\": \"BOND\", \"sri\": 2, \"depotAccountId\": %d, \"openingUnits\": 1, \"openingPrice\": 50, \"openingDate\": \"%s\"}"
                        .formatted(depot, month.minusMonths(3).atDay(1)))), "$.position.id");
        String item = body(post("/api/planned-items").contentType(MediaType.APPLICATION_JSON).content(
                "{\"name\": \"Sparplan Welt\", \"amount\": 250, \"saving\": true, \"rhythmUnit\": \"MONTH\", \"rhythmCount\": 1, \"anchorDate\": \"%s\", \"validFrom\": \"%s\"}"
                        .formatted(month.minusMonths(2).atDay(1), month.minusMonths(2))));
        itemKey = JsonPath.read(item, "$.itemKey");
    }

    private String split(YearMonth from, String shares) {
        return "{\"validFrom\": \"%s\", \"shares\": %s}".formatted(from, shares);
    }

    @Test
    void aSplitLeavesTheRestOpenAndRunsAskToBeConfirmed() throws Exception {
        mockMvc.perform(put("/api/savings-plans/{key}/split", itemKey).contentType(MediaType.APPLICATION_JSON)
                        .content(split(month.minusMonths(2),
                                "[{\"assetId\": %d, \"amount\": 150}, {\"assetId\": %d, \"amount\": 50}]".formatted(etf, bond))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].name").value("Sparplan Welt"))
                .andExpect(jsonPath("$[0].open").value(50.00))
                .andExpect(jsonPath("$[0].split[0].aboutUnits").value(1.5))
                .andExpect(jsonPath("$[0].runs.length()").value(3))
                .andExpect(jsonPath("$[0].runs[2].state").value("OPEN"))
                // R69: the depot has no cash yet, so each open run lacks its 200 €
                .andExpect(jsonPath("$[0].runs[2].shortfall").value(200.00));

        // Confirm the oldest month with the units of the statement, skip the next
        mockMvc.perform(post("/api/savings-plans/{key}/runs", itemKey).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"month\": \"%s\", \"state\": \"DONE\", \"buys\": [{\"assetId\": %d, \"units\": 1.5}, {\"assetId\": %d, \"units\": 1}]}"
                                .formatted(month.minusMonths(2), etf, bond)))
                .andExpect(jsonPath("$[0].runs[2].state").value("DONE"))
                .andExpect(jsonPath("$[0].runs[2].shortfall").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$[0].runs[0].shortfall").value(400.00));
        // R69: the buys pay from the depot cash; the money came there by the transfer of the budget
        mockMvc.perform(get("/api/wealth"))
                .andExpect(jsonPath("$.depotList[0].cash").value(-200.0))
                .andExpect(jsonPath("$.depotList[0].cost").value(350.0));
        mockMvc.perform(get("/api/assets/{id}", etf)).andExpect(jsonPath("$.position.units").value(2.5));
        mockMvc.perform(post("/api/savings-plans/{key}/runs", itemKey).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"month\": \"%s\", \"state\": \"SKIPPED\"}".formatted(month.minusMonths(1))))
                .andExpect(jsonPath("$[0].runs[1].state").value("SKIPPED"));
        mockMvc.perform(post("/api/savings-plans/{key}/runs", itemKey).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"month\": \"%s\", \"state\": \"SKIPPED\"}".formatted(month.minusMonths(1))))
                .andExpect(status().isConflict());
    }

    @Test
    void aSplitAboveTheRateAndAForeignPlanAreRefused() throws Exception {
        mockMvc.perform(put("/api/savings-plans/{key}/split", itemKey).contentType(MediaType.APPLICATION_JSON)
                        .content(split(month, "[{\"assetId\": %d, \"amount\": 300}]".formatted(etf))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("shares"));
        mockMvc.perform(put("/api/savings-plans/{key}/split", java.util.UUID.randomUUID()).contentType(MediaType.APPLICATION_JSON)
                        .content(split(month, "[]")))
                .andExpect(status().isNotFound());
    }

    @Test
    void aOneTimeInvestmentIsSplitInEuroAndPercent() throws Exception {
        mockMvc.perform(post("/api/distribution").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\": 1000, \"parts\": [{\"assetId\": %d, \"euro\": 400}, {\"assetId\": %d, \"percent\": 50}]}"
                                .formatted(etf, bond)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.amounts[0].amount").value(400.00))
                .andExpect(jsonPath("$.amounts[1].amount").value(300.00))
                .andExpect(jsonPath("$.amounts[1].aboutUnits").value(6.0))
                .andExpect(jsonPath("$.open").value(300.00));
    }

    private String savingItem(String name, int amount, String extra) throws Exception {
        return body(post("/api/planned-items").contentType(MediaType.APPLICATION_JSON).content(
                "{\"name\": \"%s\", \"amount\": %d, \"saving\": true, \"rhythmUnit\": \"MONTH\", \"rhythmCount\": 1, \"anchorDate\": \"%s\", \"validFrom\": \"%s\"%s}"
                        .formatted(name, amount, month.minusMonths(1).atDay(1), month.minusMonths(1), extra)));
    }

    @Test
    void aSavingItemInADepotIsASavingsPlanAndItsRunsBuyThere() throws Exception {
        long depotB = id(body(post("/api/bank-accounts").contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\": \"Depot B\", \"role\": \"DEPOT\"}")), "$.id");
        String created = savingItem("Sparplan B", 100, ", \"depotAccountId\": " + depotB);
        org.assertj.core.api.Assertions.assertThat((String) JsonPath.read(created, "$.depotAccountName")).isEqualTo("Depot B");
        String keyB = JsonPath.read(created, "$.itemKey");

        // R69: only a saving item with a depot or a split is a savings plan; the item of setUp has neither yet
        mockMvc.perform(get("/api/savings-plans"))
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].name").value("Sparplan B"))
                .andExpect(jsonPath("$[0].depotName").value("Depot B"))
                .andExpect(jsonPath("$[0].open").value(100.00));

        mockMvc.perform(put("/api/savings-plans/{key}/split", keyB).contentType(MediaType.APPLICATION_JSON)
                        .content(split(month.minusMonths(1), "[{\"assetId\": %d, \"amount\": 100}]".formatted(etf))))
                .andExpect(status().isOk());
        // The asset was bought into Depot A before; the run of a saving item in Depot B buys into Depot B
        mockMvc.perform(post("/api/savings-plans/{key}/runs", keyB).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"month\": \"%s\", \"state\": \"DONE\", \"buys\": [{\"assetId\": %d, \"units\": 1}]}"
                                .formatted(month.minusMonths(1), etf)))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/wealth"))
                .andExpect(jsonPath("$.depotList[?(@.name == 'Depot B')].cost").value(org.hamcrest.Matchers.contains(100.0)))
                .andExpect(jsonPath("$.depotList[?(@.name == 'Depot A')].cost").value(org.hamcrest.Matchers.contains(150.0)));
    }

    @Test
    void onlyASavingItemGoesToADepotAndOnlyToADepot() throws Exception {
        long giro = id(body(post("/api/bank-accounts").contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\": \"Konto B\", \"role\": \"EVERYDAY\"}")), "$.id");
        mockMvc.perform(post("/api/planned-items").contentType(MediaType.APPLICATION_JSON).content(
                        "{\"name\": \"Sparen B\", \"amount\": 50, \"saving\": true, \"validFrom\": \"%s\", \"depotAccountId\": %d}"
                                .formatted(month, giro)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("depotAccountId"));
    }

    @Test
    void theSparrateFlowsIntoSavingsPlansSpartoepfeAndWhatIsFree() throws Exception {
        long goal = id(body(post("/api/saving-goals").contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\": \"Notgroschen\", \"targetAmount\": 3000}")), "$.id");
        savingItem("Notgroschen monatlich", 60, ", \"savingGoalId\": " + goal);
        savingItem("Sparen frei", 80, "");
        mockMvc.perform(put("/api/savings-plans/{key}/split", itemKey).contentType(MediaType.APPLICATION_JSON)
                        .content(split(month.minusMonths(2),
                                "[{\"assetId\": %d, \"amount\": 150}, {\"assetId\": %d, \"amount\": 50}]".formatted(etf, bond))))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/savings-plans/flow"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rate").value(390.00))
                .andExpect(jsonPath("$.plans").value(250.00))
                .andExpect(jsonPath("$.pots").value(60.00))
                .andExpect(jsonPath("$.free").value(80.00))
                .andExpect(jsonPath("$.planList[0].name").value("Sparplan Welt"))
                .andExpect(jsonPath("$.planList[0].parts[0].monthly").value(150.00))
                .andExpect(jsonPath("$.planList[0].open").value(50.00))
                .andExpect(jsonPath("$.potList[0].name").value("Notgroschen"))
                .andExpect(jsonPath("$.potList[0].kind").value("GOAL"))
                .andExpect(jsonPath("$.potList[0].monthly").value(60.00))
                .andExpect(jsonPath("$.potList[0].goal").value(3000.00));
    }

    private void splitFrom(YearMonth from, String key) throws Exception {
        mockMvc.perform(put("/api/savings-plans/{key}/split", key).contentType(MediaType.APPLICATION_JSON)
                        .content(split(from, "[{\"assetId\": %d, \"amount\": 200}]".formatted(etf))))
                .andExpect(status().isOk());
    }

    private void run(YearMonth of, String key, String state) throws Exception {
        mockMvc.perform(post("/api/savings-plans/{key}/runs", key).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"month\": \"%s\", \"state\": \"%s\", \"buys\": [{\"assetId\": %d, \"units\": 2}]}"
                                .formatted(of, state, etf)))
                .andExpect(status().isOk());
    }

    private String terms(YearMonth of) throws Exception {
        return body(get("/api/terms").param("from", of.atDay(1).toString()).param("to", of.atEndOfMonth().toString()));
    }

    private String term(YearMonth of) throws Exception {
        String json = terms(of);
        return JsonPath.read(json, "$[0].status") + " " + JsonPath.read(json, "$[0].open") + " " + JsonPath.read(json, "$[0].run");
    }

    private void pay(YearMonth of) throws Exception {
        long item = id(terms(of), "$[0].itemId");
        mockMvc.perform(post("/api/terms/paid").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"itemId\": %d, \"date\": \"%s\"}".formatted(item, of.atDay(1))))
                .andExpect(status().isCreated());
    }

    /** The open terms on the start page, what was saved, and the expected balance of the Girokonto (P12). */
    private void expectSums(int count, double open, double saved, double expectedBalance) throws Exception {
        mockMvc.perform(get("/api/dashboard").param("month", month.toString()))
                .andExpect(jsonPath("$.expected.count").value(count))
                .andExpect(jsonPath("$.expected.total").value(open))
                .andExpect(jsonPath("$.saving.actual").value(saved));
        mockMvc.perform(get("/api/notifications"))
                .andExpect(jsonPath("$[?(@.kind == 'LOWER_LIMIT')].expected").value(expectedBalance));
    }

    @Test
    void aTermIsDoneByThePurchaseAndItsMoneyCountsOnce() throws Exception {
        splitFrom(month, itemKey);
        // Before the first split the transfer fulfils the term as before
        pay(month.minusMonths(1));
        assertThat(term(month.minusMonths(1))).isEqualTo("FULFILLED false null");

        // 250 € left in the month before, 250 € still to leave
        assertThat(term(month)).endsWith(" true OPEN");
        expectSums(1, -250.00, 0.00, -500.00);

        // Bought from the depot cash before the transfer is booked: done, the 250 € still leave the account
        run(month, itemKey, "DONE");
        assertThat(term(month)).isEqualTo("FULFILLED true DONE");
        expectSums(1, -250.00, 0.00, -500.00);

        pay(month);
        assertThat(term(month)).isEqualTo("FULFILLED false DONE");
        expectSums(0, 0.00, 250.00, -500.00);
    }

    @Test
    void transferredMoneyIsInTheDepotUntilTheRunIsAnswered() throws Exception {
        splitFrom(month, itemKey);
        pay(month);
        assertThat(term(month)).isEqualTo("TRANSFERRED false OPEN");
        expectSums(0, 0.00, 250.00, -250.00);

        run(month, itemKey, "SKIPPED");
        assertThat(term(month)).isEqualTo("TRANSFERRED false SKIPPED");
        expectSums(0, 0.00, 250.00, -250.00);
    }

    @Test
    void aSkippedRunDropsTheTermFromTheOpenSums() throws Exception {
        splitFrom(month, itemKey);
        run(month, itemKey, "SKIPPED");

        assertThat(term(month)).isEqualTo("SKIPPED false SKIPPED");
        mockMvc.perform(get("/api/dashboard").param("month", month.toString()))
                .andExpect(jsonPath("$.expected.count").value(0));
        mockMvc.perform(get("/api/notifications")).andExpect(jsonPath("$[?(@.kind == 'LOWER_LIMIT')]").isEmpty());
    }

    @Test
    void anAutomaticTransferIsEnteredAfterThePurchaseButNotForASkippedRun() throws Exception {
        YearMonth last = month.minusMonths(1);
        String key = JsonPath.read(savingItem("Sparplan Auto", 200, ", \"entryMode\": \"AUTO\""), "$.itemKey");
        splitFrom(last, key);
        run(last, key, "DONE");
        run(month, key, "SKIPPED");

        assertThat(JsonPath.<java.util.List<Object>>read(terms(last), "$[?(@.name == 'Sparplan Auto')].transactionId"))
                .doesNotContainNull().hasSize(1);
        assertThat(JsonPath.<java.util.List<Object>>read(terms(month), "$[?(@.name == 'Sparplan Auto')].transactionId"))
                .containsOnlyNulls().hasSize(1);
    }

    /** Runs are kept per month: one answer counts for every term of a weekly item in it, the money per term. */
    @Test
    void severalTermsOfAMonthShareItsRun() throws Exception {
        YearMonth last = month.minusMonths(1);
        String key = JsonPath.read(body(post("/api/planned-items").contentType(MediaType.APPLICATION_JSON).content(
                "{\"name\": \"Sparplan Woche\", \"amount\": 200, \"saving\": true, \"rhythmUnit\": \"WEEK\", \"rhythmCount\": 1, \"anchorDate\": \"%s\", \"validFrom\": \"%s\"}"
                        .formatted(last.atDay(1), last))), "$.itemKey");
        splitFrom(last, key);
        run(last, key, "DONE");

        String json = terms(last);
        assertThat(JsonPath.<java.util.List<String>>read(json, "$[?(@.name == 'Sparplan Woche')].status"))
                .hasSizeGreaterThanOrEqualTo(4).containsOnly("FULFILLED");
        assertThat(JsonPath.<java.util.List<Boolean>>read(json, "$[?(@.name == 'Sparplan Woche')].open")).containsOnly(true);
    }
}
