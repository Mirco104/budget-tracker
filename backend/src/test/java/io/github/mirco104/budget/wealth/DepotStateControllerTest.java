package io.github.mirco104.budget.wealth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import io.github.mirco104.budget.TestUsers;
import io.github.mirco104.budget.user.UserService;
import jakarta.persistence.EntityManager;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

/** AP 40a: the states of the depots (R72 to R78), what they count (R76, R83) and the change of the precision (R71). */
@SpringBootTest
@Transactional
class DepotStateControllerTest {

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private UserService userService;

    @Autowired
    private Clock clock;

    @Autowired
    private EntityManager entityManager;

    private MockMvc mockMvc;
    private LocalDate today;
    private long depot;
    private long etf;

    @BeforeEach
    void setUp() throws Exception {
        mockMvc = TestUsers.mockMvcFor(context, TestUsers.create(userService, "person-s@example.test"));
        today = LocalDate.now(clock);
        depot = account(mockMvc, "Depot A");
        etf = asset(mockMvc, "Welt-ETF");
    }

    private long account(MockMvc mvc, String name) throws Exception {
        return ((Number) JsonPath.read(ok(mvc, post("/api/bank-accounts"), "{\"name\": \"%s\", \"role\": \"DEPOT\"}".formatted(name)),
                "$.id")).longValue();
    }

    private long asset(MockMvc mvc, String name) throws Exception {
        return ((Number) JsonPath.read(ok(mvc, post("/api/assets"),
                "{\"name\": \"%s\", \"assetClass\": \"ETF\", \"sri\": 4}".formatted(name)), "$.position.id")).longValue();
    }

    private String ok(MockMvc mvc, MockHttpServletRequestBuilder request, String body) throws Exception {
        String result = mvc.perform(request.contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().is2xxSuccessful()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        entityManager.flush();
        entityManager.clear();
        return result;
    }

    private String read(String url) throws Exception {
        return mockMvc.perform(get(url)).andExpect(status().isOk()).andReturn().getResponse()
                .getContentAsString(StandardCharsets.UTF_8);
    }

    private ResultActions send(String part, String body) throws Exception {
        return mockMvc.perform(put("/api/depots/state/" + part).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private void save(String part, String body) throws Exception {
        ok(mockMvc, put("/api/depots/state/" + part), body);
    }

    private String holdings(LocalDate date, String cash, String... lines) {
        return "{\"date\": \"%s\", \"depots\": [{\"accountId\": %d, \"cash\": %s, \"holdings\": [%s]}]}"
                .formatted(date, depot, cash, String.join(",", lines));
    }

    private static String line(long asset, String units, String average, String price) {
        return "{\"assetId\": %d, \"units\": %s, \"averagePrice\": %s, \"price\": %s}".formatted(asset, units, average, price);
    }

    private String totals(LocalDate date, String total) {
        return "{\"date\": \"%s\", \"depots\": [{\"accountId\": %d, \"total\": %s}]}".formatted(date, depot, total);
    }

    private void level(String level) throws Exception {
        ok(mockMvc, put("/api/account/wealth-level"), "{\"level\": \"%s\"}".formatted(level));
    }

    @Test
    void holdingsAreSavedWithPriceAndCashAndFilledInAgain() throws Exception {
        mockMvc.perform(get("/api/depots/state"))
                .andExpect(jsonPath("$.due").value(true))
                .andExpect(jsonPath("$.lastDate").isEmpty())
                .andExpect(jsonPath("$.depots[0].name").value("Depot A"))
                .andExpect(jsonPath("$.depots[0].total").isEmpty())
                .andExpect(jsonPath("$.depots[0].holdings").isEmpty());

        save("holdings", holdings(today, "50.5", line(etf, "3", "0.001234", "0.002")));

        mockMvc.perform(get("/api/depots/state"))
                .andExpect(jsonPath("$.due").value(false))
                .andExpect(jsonPath("$.lastDate").value(today.toString()))
                .andExpect(jsonPath("$.depots[0].cash").value(50.5))
                .andExpect(jsonPath("$.depots[0].stateDate").value(today.toString()))
                .andExpect(jsonPath("$.depots[0].holdings[0].units").value(3))
                .andExpect(jsonPath("$.depots[0].holdings[0].price").value(0.002));
    }

    @Test
    void theAveragePriceIsExactEnoughToKeepTheCost() throws Exception {
        save("holdings", holdings(today, "null", line(etf, "3000", "0.333333", "null")));
        String state = read("/api/depots/state");
        Object average = JsonPath.read(state, "$.depots[0].holdings[0].averagePrice");
        save("holdings", holdings(today, "null", line(etf, "3000", average.toString(), "null")));

        mockMvc.perform(get("/api/wealth")).andExpect(jsonPath("$.depotList[0].cost").value(1000.00));
    }

    /** Many units of a very cheap asset, bought by a savings plan with 12 decimals. */
    @Test
    void savingAPrefilledHoldingUnchangedKeepsTheCostOfATinyPrice() throws Exception {
        ok(mockMvc, post("/api/security-trades"), ("{\"assetId\": %d, \"kind\": \"BUY\", \"date\": \"%s\", \"units\": 37037037.037037, "
                + "\"price\": 0.0000027, \"depotAccountId\": %d}").formatted(etf, today.minusDays(1), depot));
        String state = read("/api/depots/state");
        String units = new java.math.BigDecimal(JsonPath.read(state, "$.depots[0].holdings[0].units").toString()).toPlainString();
        String average = new java.math.BigDecimal(JsonPath.read(state, "$.depots[0].holdings[0].averagePrice").toString()).toPlainString();

        save("holdings", holdings(today, "null", line(etf, units, average, "null")));

        mockMvc.perform(get("/api/wealth")).andExpect(jsonPath("$.depotList[0].cost").value(100.00));
    }

    // --- R74, R75: the state of the chosen day ---

    private void trade(long asset, String kind, LocalDate date, String units, String price, boolean paid) throws Exception {
        ok(mockMvc, post("/api/security-trades"), ("{\"assetId\": %d, \"kind\": \"%s\", \"date\": \"%s\", \"units\": %s, "
                + "\"price\": %s, \"depotAccountId\": %d, \"accountId\": %s}")
                .formatted(asset, kind, date, units, price, depot, paid ? depot : "null"));
    }

    private void transfer(LocalDate date, String amount) throws Exception {
        long giro = ((Number) JsonPath.read(ok(mockMvc, post("/api/bank-accounts"), "{\"name\": \"Konto %s\"}".formatted(date)),
                "$.id")).longValue();
        ok(mockMvc, post("/api/transactions"), """
                {"amount": -%s, "description": "Sparen", "date": "%s", "accountId": %d, "targetAccountId": %d,
                 "transfer": true, "saving": true, "withdrawal": false}""".formatted(amount, date, giro, depot));
    }

    private static String plain(Object number) {
        return number == null ? "null" : new java.math.BigDecimal(number.toString()).toPlainString();
    }

    /** Sends the holdings of the day back as the dialog does when nobody changes a field. */
    private void saveHoldingsUnchanged(LocalDate day) throws Exception {
        String state = read("/api/depots/state?date=" + day);
        List<java.util.Map<String, Object>> held = JsonPath.read(state, "$.depots[0].holdings");
        save("holdings", holdings(day, plain(JsonPath.read(state, "$.depots[0].cash")), held.stream()
                .map(h -> line(((Number) h.get("assetId")).longValue(), plain(h.get("units")), plain(h.get("averagePrice")),
                        plain(h.get("price")))).toArray(String[]::new)));
    }

    /** What the user sees today. */
    private List<String> numbersOfToday() throws Exception {
        return List.of(read("/api/wealth").replaceAll("\"priceDate\":\"[^\"]*\"", ""),
                JsonPath.read(read("/api/assets/" + etf), "$.position.units").toString(),
                JsonPath.read(read("/api/assets/" + etf), "$.position.cost").toString(),
                JsonPath.read(read("/api/assets/" + etf), "$.position.realized").toString(),
                JsonPath.read(read("/api/depots/state"), "$.depots[0]['total', 'cash']").toString());
    }

    @Test
    void savingTheHoldingsOfAnEarlierDayUnchangedChangesNoNumberOfToday() throws Exception {
        save("holdings", holdings(today.minusDays(40), "5000", line(etf, "3", "33.333333", "90")));
        trade(etf, "BUY", today.minusDays(20), "7", "101.37", true);
        transfer(today.minusDays(15), "200");
        trade(etf, "SELL", today.minusDays(10), "4", "110.11", true);
        ok(mockMvc, post("/api/assets/{id}/prices", etf), "{\"date\": \"%s\", \"price\": 120}".formatted(today.minusDays(5)));

        mockMvc.perform(get("/api/depots/state").param("date", today.minusDays(30).toString()))
                .andExpect(jsonPath("$.depots[0].cash").value(5000.00))
                .andExpect(jsonPath("$.depots[0].stateDate").value(today.minusDays(40).toString()))
                .andExpect(jsonPath("$.depots[0].holdings[0].units").value(3))
                .andExpect(jsonPath("$.depots[0].holdings[0].averagePrice").value(33.333333))
                .andExpect(jsonPath("$.depots[0].holdings[0].price").value(90));
        // Before the first holdings only the bookings count, like in the history (R63, decision 153)
        mockMvc.perform(get("/api/depots/state").param("date", today.minusDays(50).toString()))
                .andExpect(jsonPath("$.depots[0].cash").value(0.00))
                .andExpect(jsonPath("$.depots[0].total").isEmpty())
                .andExpect(jsonPath("$.depots[0].holdings").isEmpty());

        List<String> before = numbersOfToday();
        for (int days : List.of(50, 40, 30, 20, 17, 15, 12, 10, 7, 5, 1, 0)) {
            saveHoldingsUnchanged(today.minusDays(days));
            assertThat(numbersOfToday()).as("saved %d days ago", days).isEqualTo(before);
        }
    }

    /** Decision 153: the cash is what is there on the day, and saving it unchanged changes no day of the history. */
    @Test
    void savingAnEarlierDayUnchangedChangesNoDayOfTheHistory() throws Exception {
        transfer(today.minusDays(170), "200");
        transfer(today.minusDays(130), "200");
        save("holdings", holdings(today.minusDays(125), "0", line(etf, "4", "100", "100")));
        transfer(today.minusDays(100), "200");
        save("holdings", holdings(today.minusDays(90), "20", line(etf, "6", "100", "110")));
        transfer(today.minusDays(60), "200");
        // A balance without holdings, 80 less than the bookings say
        ok(mockMvc, post("/api/bank-accounts/{id}/balances", depot),
                "{\"date\": \"%s\", \"amount\": 140}".formatted(today.minusDays(20)));

        for (var cash : java.util.Map.of(180, 0, 150, 200, 126, 400, 125, 0, 95, 200, 90, 20, 70, 20, 40, 220).entrySet()) {
            assertThat(JsonPath.<Double>read(read("/api/depots/state?date=" + today.minusDays(cash.getKey())),
                    "$.depots[0].cash")).as("%d days ago", cash.getKey()).isEqualTo(cash.getValue().doubleValue());
        }
        String history = read("/api/wealth/history?period=MAX");
        List<String> before = numbersOfToday();
        for (int days : List.of(165, 126, 125, 110, 95, 90, 70, 40, 20, 5)) {
            saveHoldingsUnchanged(today.minusDays(days));
            assertThat(read("/api/wealth/history?period=MAX")).as("saved %d days ago", days).isEqualTo(history);
            assertThat(numbersOfToday()).as("saved %d days ago", days).isEqualTo(before);
        }
    }

    @Test
    void savingTheTotalOfAnEarlierDayUnchangedChangesNoNumberOfToday() throws Exception {
        level("TOTAL");
        save("totals", totals(today.minusDays(40), "1000"));
        transfer(today.minusDays(30), "200");
        save("totals", totals(today.minusDays(20), "1300"));
        transfer(today.minusDays(10), "150");

        String url = "/api/depots/state?date=";
        assertThat(JsonPath.<Object>read(read(url + today.minusDays(50)), "$.depots[0].total")).isNull();
        assertThat(JsonPath.<Double>read(read(url + today.minusDays(25)), "$.depots[0].total")).isEqualTo(1200);
        assertThat(JsonPath.<Double>read(read(url + today), "$.depots[0].total")).isEqualTo(1450);

        List<String> before = numbersOfToday();
        for (int days : List.of(40, 35, 30, 25, 20, 15, 10, 5, 0)) {
            LocalDate day = today.minusDays(days);
            save("totals", totals(day, plain(JsonPath.read(read(url + day), "$.depots[0].total"))));
            assertThat(numbersOfToday()).as("saved %d days ago", days).isEqualTo(before);
        }
    }

    /** R76: with Gesamtwert the younger entry counts, so the holdings fill in the total. */
    @Test
    void theTotalOfADepotWithHoldingsIsTheirValueAndStaysOpenToLaterPrices() throws Exception {
        save("holdings", holdings(today.minusDays(40), "100", line(etf, "10", "50", "60")));
        trade(etf, "BUY", today.minusDays(20), "2", "70", true);
        ok(mockMvc, post("/api/assets/{id}/prices", etf), "{\"date\": \"%s\", \"price\": 80}".formatted(today.minusDays(5)));
        level("TOTAL");
        String url = "/api/depots/state?date=";
        assertThat(JsonPath.<Double>read(read(url + today.minusDays(30)), "$.depots[0].total")).isEqualTo(700);

        List<String> before = numbersOfToday();
        for (int days : List.of(30, 15, 5, 1, 0)) {
            LocalDate day = today.minusDays(days);
            save("totals", totals(day, plain(JsonPath.read(read(url + day), "$.depots[0].total"))));
            assertThat(numbersOfToday()).as("saved %d days ago", days).isEqualTo(before);
        }
        // The month is done, and a price after it still counts (R75)
        mockMvc.perform(get("/api/depots/state")).andExpect(jsonPath("$.due").value(false))
                .andExpect(jsonPath("$.depots[0].totalDate").value(today.toString()));
        ok(mockMvc, post("/api/assets/{id}/prices", etf), "{\"date\": \"%s\", \"price\": 90}".formatted(today));
        assertThat(numbersOfToday()).isNotEqualTo(before);
        // A total that was changed counts
        save("totals", totals(today, "1500"));
        mockMvc.perform(get("/api/wealth")).andExpect(jsonPath("$.depotList[0].value").value(1500.00));
    }

    /** 10 units, worth 900 ten days ago and 1200 today. */
    private void tenUnits() throws Exception {
        trade(etf, "BUY", today.minusDays(40), "10", "80", false);
        for (String price : List.of("10:90", "0:120")) {
            ok(mockMvc, post("/api/assets/{id}/prices", etf), "{\"date\": \"%s\", \"price\": %s}"
                    .formatted(today.minusDays(Integer.parseInt(price.split(":")[0])), price.split(":")[1]));
        }
        level("TOTAL");
    }

    private double totalOn(LocalDate day) throws Exception {
        return JsonPath.<Double>read(read("/api/depots/state?date=" + day), "$.depots[0].total");
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void theOrderInWhichTotalsAreEnteredDoesNotMatter(boolean confirmedFirst) throws Exception {
        tenUnits();
        LocalDate confirmed = today.minusDays(10);
        LocalDate older = today.minusDays(16);
        save("totals", confirmedFirst ? totals(confirmed, "900") : totals(older, "700"));
        save("totals", confirmedFirst ? totals(older, "700") : totals(confirmed, "900"));

        assertThat(totalOn(older)).isEqualTo(700);
        assertThat(totalOn(confirmed)).isEqualTo(900);
        assertThat(totalOn(today)).isEqualTo(900);
        mockMvc.perform(get("/api/wealth")).andExpect(jsonPath("$.depotList[0].value").value(900.00));
    }

    @Test
    void aConfirmedTotalStaysWhenItsPurchaseIsDeleted() throws Exception {
        tenUnits();
        save("totals", totals(today.minusDays(10), "900"));
        assertThat(totalOn(today)).isEqualTo(1200);
        long purchase = entityManager.createQuery("select t.id from SecurityTrade t where t.asset.id = :id", Long.class)
                .setParameter("id", etf).getSingleResult();

        mockMvc.perform(delete("/api/security-trades/{id}", purchase)).andExpect(status().is2xxSuccessful());

        assertThat(totalOn(today.minusDays(10))).isEqualTo(900);
        assertThat(totalOn(today)).isEqualTo(900);
        mockMvc.perform(get("/api/wealth")).andExpect(jsonPath("$.depotList[0].value").value(900.00));
    }

    @Test
    void correctingATotalBackToTheValueOfTheHoldingsConfirmsThemAgain() throws Exception {
        tenUnits();
        save("totals", totals(today.minusDays(10), "950"));
        assertThat(totalOn(today)).isEqualTo(950);

        save("totals", totals(today.minusDays(10), "900"));

        assertThat(totalOn(today.minusDays(10))).isEqualTo(900);
        assertThat(totalOn(today)).isEqualTo(1200);
    }

    @Test
    void whatIsDueDoesNotDependOnTheDay() throws Exception {
        save("holdings", holdings(today, "10", line(etf, "1", "1", "1")));
        mockMvc.perform(get("/api/depots/state").param("date", today.minusMonths(3).toString()))
                .andExpect(jsonPath("$.due").value(false))
                .andExpect(jsonPath("$.lastDate").value(today.toString()))
                .andExpect(jsonPath("$.depots[0].stateDate").isEmpty());
        mockMvc.perform(get("/api/depots/state").param("date", today.plusDays(1).toString())).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("date"));
    }

    @Test
    void anAssetInTwoDepotsHasOnePrice() throws Exception {
        long other = account(mockMvc, "Depot B");
        String body = "{\"date\": \"%s\", \"depots\": [{\"accountId\": %d, \"holdings\": [%s]}, {\"accountId\": %d, \"holdings\": [%s]}]}";

        send("holdings", body.formatted(today, depot, line(etf, "1", "90", "110"), other, line(etf, "2", "90", "98")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("depots[1].holdings[0].price"))
                .andExpect(jsonPath("$.errors[0].message").value(org.hamcrest.Matchers.containsString("Welt-ETF")));
        save("holdings", body.formatted(today, depot, line(etf, "1", "90", "110"), other, line(etf, "2", "90", "110.00")));

        mockMvc.perform(get("/api/assets/{id}", etf)).andExpect(jsonPath("$.position.value").value(330.00));
    }

    @Test
    void anErrorNamesTheAssetTheDepotAndTheField() throws Exception {
        long bond = asset(mockMvc, "Anleihe-ETF");
        send("holdings", holdings(today, "1", line(bond, "1", "1", "null"), line(etf, "2", "null", "null")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("depots[0].holdings[1].averagePrice"))
                .andExpect(jsonPath("$.errors[0].message").value(org.hamcrest.Matchers.stringContainsInOrder("Welt-ETF", "Depot A")));
    }

    @Test
    void aSecondSaveOnTheSameDayReplacesTheFirst() throws Exception {
        long bond = asset(mockMvc, "Anleihe-ETF");
        save("holdings", holdings(today, "10", line(etf, "10", "100", "110"), line(bond, "5", "50", "null")));
        save("holdings", holdings(today, "20", line(etf, "12", "101", "111")));

        mockMvc.perform(get("/api/assets/{id}", etf))
                .andExpect(jsonPath("$.trades.length()").value(1))
                .andExpect(jsonPath("$.prices.length()").value(1))
                .andExpect(jsonPath("$.position.units").value(12))
                .andExpect(jsonPath("$.position.value").value(1332.00));
        // R74: only the named assets are replaced
        mockMvc.perform(get("/api/assets/{id}", bond)).andExpect(jsonPath("$.position.units").value(5));
        mockMvc.perform(get("/api/bank-accounts/{id}/balances", depot))
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].amount").value(20.00));
    }

    @Test
    void aHoldingSetsOnlyItsOwnDepot() throws Exception {
        long other = account(mockMvc, "Depot B");
        save("holdings", holdings(today.minusDays(1), "null", line(etf, "10", "100", "100")));
        save("holdings", ("{\"date\": \"%s\", \"depots\": [{\"accountId\": %d, \"holdings\": [%s]}]}")
                .formatted(today, other, line(etf, "5", "130", "100")));

        mockMvc.perform(get("/api/assets/{id}", etf))
                .andExpect(jsonPath("$.position.units").value(15))
                .andExpect(jsonPath("$.position.cost").value(1650.00));

        // Merged into one depot the later holding does not replace the other one (ticket #139)
        ok(mockMvc, post("/api/bank-accounts/{id}/merge", other), "{\"targetId\": %d}".formatted(depot));
        mockMvc.perform(get("/api/assets/{id}", etf))
                .andExpect(jsonPath("$.position.units").value(15))
                .andExpect(jsonPath("$.position.cost").value(1650.00))
                .andExpect(jsonPath("$.position.depots.length()").value(1));
    }

    @Test
    void zeroUnitsTakeAnAssetOutOfTheDepot() throws Exception {
        save("holdings", holdings(today.minusDays(1), "null", line(etf, "10", "100", "null")));
        save("holdings", holdings(today, "null", line(etf, "0", "null", "null")));

        mockMvc.perform(get("/api/depots/state"))
                .andExpect(jsonPath("$.depots[0].holdings").isEmpty())
                .andExpect(jsonPath("$.depots[0].stateDate").value(today.toString()));
        // R86: it still counts in the history, so it can be unselected
        mockMvc.perform(get("/api/wealth/allocation"))
                .andExpect(jsonPath("$.sold[*].label").value(org.hamcrest.Matchers.hasItem("Welt-ETF")));
        // Only a holding may have 0 units
        mockMvc.perform(post("/api/security-trades").contentType(MediaType.APPLICATION_JSON).content(
                        "{\"assetId\": %d, \"kind\": \"BUY\", \"date\": \"%s\", \"units\": 0, \"price\": 1, \"depotAccountId\": %d}"
                                .formatted(etf, today, depot)))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value("units"));
    }

    @Test
    void wrongDatesAndForeignIdsAreRefused() throws Exception {
        MockMvc stranger = TestUsers.mockMvcFor(context, TestUsers.create(userService, "person-x@example.test"));
        long foreignDepot = account(stranger, "Depot X");
        long foreignAsset = asset(stranger, "Fremd-ETF");

        send("holdings", holdings(today.plusDays(1), "1")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("date"));
        send("totals", totals(today.plusDays(1), "1")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("date"));
        send("holdings", holdings(today, "1", line(foreignAsset, "1", "1", "null"))).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("depots"));
        send("totals", totals(today, "1").replace("" + depot, "" + foreignDepot)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("depots"));
        send("reconcile", "{\"depots\": [{\"accountId\": %d, \"holdings\": []}]}".formatted(foreignDepot))
                .andExpect(status().isBadRequest());
        send("holdings", holdings(today, "1").replace("]}]}", "]}], \"level\": \"TOTAL\"}")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("level"));
        send("totals", totals(today, "-1")).andExpect(status().isBadRequest());
    }

    @Test
    void savingHoldingsCanSwitchThePrecision() throws Exception {
        level("TOTAL");
        save("holdings", holdings(today, "0", line(etf, "1", "100", "100")).replaceFirst("\\{", "{\"level\": \"HOLDINGS\", "));
        mockMvc.perform(get("/api/auth/me")).andExpect(jsonPath("$.wealthLevel").value("HOLDINGS"));
    }

    @Test
    void aTotalIsTheWholeDepotAndLeavesTheAccounts() throws Exception {
        level("TOTAL");
        save("totals", totals(today.minusDays(40), "1000"));
        save("totals", totals(today, "900"));
        save("totals", totals(today, "1200"));

        mockMvc.perform(get("/api/depots/state"))
                .andExpect(jsonPath("$.depots[0].total").value(1200.00))
                .andExpect(jsonPath("$.due").value(false));
        mockMvc.perform(get("/api/wealth"))
                .andExpect(jsonPath("$.netWorth").value(1200.00))
                .andExpect(jsonPath("$.accounts").value(0.00))
                .andExpect(jsonPath("$.accountList[?(@.name == 'Depot A')]").isEmpty())
                .andExpect(jsonPath("$.depotList[0].whole").value(true))
                .andExpect(jsonPath("$.depotList[0].cost").value(1000.00))
                .andExpect(jsonPath("$.depotList[0].performance").value(200.00));
        mockMvc.perform(get("/api/wealth/allocation").param("by", "PLACE"))
                // Only the depot; the everyday account has no balance (R110)
                .andExpect(jsonPath("$.groups.length()").value(1))
                .andExpect(jsonPath("$.groups[0].label").value("Depot A"))
                .andExpect(jsonPath("$.groups[0].value").value(1200.00));
        mockMvc.perform(get("/api/wealth/history").param("period", "MAX"))
                .andExpect(jsonPath("$.performance").value(200.00))
                .andExpect(jsonPath("$.returnRate").value(20.00));
        // R83: the forecast starts with it, like a real asset with 5 %
        mockMvc.perform(post("/api/projection").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(jsonPath("$.start").value(1200.00))
                .andExpect(jsonPath("$.items[0].name").value("Depot A"))
                .andExpect(jsonPath("$.items[0].rate").value(5));
    }

    @Test
    void switchingThePrecisionBackAndForthChangesNoNumber() throws Exception {
        save("totals", totals(today.minusDays(100), "800"));
        save("holdings", holdings(today.minusDays(60), "100", line(etf, "10", "90", "100")));
        save("holdings", holdings(today.minusDays(20), "150", line(etf, "8", "90", "110")));
        save("totals", totals(today.minusDays(5), "2000"));

        List<String> urls = List.of("/api/wealth", "/api/wealth/allocation?by=PLACE", "/api/wealth/allocation?by=CLASS",
                "/api/wealth/history?period=MAX", "/api/wealth/history?period=M1", "/api/assets/" + etf,
                "/api/bank-accounts/" + depot + "/balances");
        List<String> before = new ArrayList<>();
        for (String url : urls) {
            before.add(read(url));
        }
        // 8 x 110 + 150; the later total does not count here
        mockMvc.perform(get("/api/wealth")).andExpect(jsonPath("$.netWorth").value(1030.00));
        // 10 x (110 - 100): the change of the basis is a payment, the 2 missing units go at the price of the day
        mockMvc.perform(get("/api/wealth/history").param("period", "MAX")).andExpect(jsonPath("$.performance").value(100.00));

        for (String level : List.of("TRADES", "TOTAL")) {
            level(level);
            mockMvc.perform(get("/api/wealth")).andExpect(jsonPath("$.netWorth").value(level.equals("TOTAL") ? 2000.00 : 1030.00));
            // The change of the basis is a payment
            mockMvc.perform(get("/api/wealth/history").param("period", "MAX")).andExpect(jsonPath("$.performance").value(100.00));
        }
        level("HOLDINGS");
        for (int i = 0; i < urls.size(); i++) {
            assertThat(read(urls.get(i))).isEqualTo(before.get(i));
        }
    }

    @Test
    void reconcilingSavesOnlyDeviatingUnitsWithTheAveragePriceSoFar() throws Exception {
        long bond = asset(mockMvc, "Anleihe-ETF");
        long unknown = asset(mockMvc, "Fonds A");
        save("holdings", holdings(today.minusDays(3), "null", line(etf, "10", "100", "null"), line(bond, "5", "50", "null")));

        String body = "{\"depots\": [{\"accountId\": %d, \"holdings\": [{\"assetId\": %d, \"units\": %s}, {\"assetId\": %d, \"units\": 5}]}]}";
        save("reconcile", body.formatted(depot, etf, "12", bond));
        save("reconcile", body.formatted(depot, etf, "11", bond));

        mockMvc.perform(get("/api/assets/{id}", etf))
                .andExpect(jsonPath("$.trades.length()").value(2))
                .andExpect(jsonPath("$.trades[1].date").value(today.toString()))
                .andExpect(jsonPath("$.position.cost").value(1100.00));
        mockMvc.perform(get("/api/assets/{id}", bond)).andExpect(jsonPath("$.trades.length()").value(1));
        send("reconcile", body.formatted(depot, unknown, "1", bond)).andExpect(status().isBadRequest());
    }

    @Test
    void aDepotWithATotalIsInUseAndGoesWithTheUser() throws Exception {
        save("totals", totals(today, "100"));
        mockMvc.perform(delete("/api/bank-accounts/{id}", depot)).andExpect(status().isConflict());

        ok(mockMvc, delete("/api/account"), "{\"password\": \"%s\"}".formatted(TestUsers.PASSWORD));
        assertThat(entityManager.createQuery("select count(v) from DepotValue v where v.account.id = :id", Long.class)
                .setParameter("id", depot).getSingleResult()).isZero();
    }

    @Test
    void theSetupOfTheWealthIsRemembered() throws Exception {
        mockMvc.perform(get("/api/auth/me"))
                .andExpect(jsonPath("$.wealthLevel").value("HOLDINGS")).andExpect(jsonPath("$.wealthSetupDone").value(false));
        mockMvc.perform(put("/api/account/wealth-setup").contentType(MediaType.APPLICATION_JSON).content("{\"done\": true}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.wealthSetupDone").value(true));
        mockMvc.perform(put("/api/account/wealth-level").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void anOmittedAssetStaysAsItIsAlsoWithZeroUnits() throws Exception {
        long bond = asset(mockMvc, "Anleihe-ETF");
        save("holdings", holdings(today.minusDays(30), "null", line(etf, "10", "100", "null")));
        save("holdings", holdings(today, "null", line(etf, "0", "null", "null"), line(bond, "5", "50", "null")));
        save("holdings", holdings(today, "null", line(bond, "6", "50", "null")));

        mockMvc.perform(get("/api/assets/{id}", etf)).andExpect(jsonPath("$.position.units").value(0));
        mockMvc.perform(get("/api/assets/{id}", bond))
                .andExpect(jsonPath("$.position.units").value(6)).andExpect(jsonPath("$.trades.length()").value(1));
    }

    @Test
    void reconcilingTheCashCountsAForgottenPurchaseOnce() throws Exception {
        long giro = ((Number) JsonPath.read(ok(mockMvc, post("/api/bank-accounts"), "{\"name\": \"Konto A\"}"), "$.id")).longValue();
        save("holdings", holdings(today.minusDays(3), "0", line(etf, "10", "100", "100")));
        ok(mockMvc, post("/api/transactions"), """
                {"amount": -500, "description": "Sparen", "date": "%s", "accountId": %d, "targetAccountId": %d,
                 "transfer": true, "saving": true, "withdrawal": false}""".formatted(today.minusDays(1), giro, depot));
        String body = "{\"depots\": [{\"accountId\": %d, \"cash\": %s, \"holdings\": [{\"assetId\": %d, \"units\": %s}]}]}";

        // Nothing deviates: nothing is saved
        save("reconcile", body.formatted(depot, "500", etf, "10"));
        mockMvc.perform(get("/api/bank-accounts/{id}/balances", depot)).andExpect(jsonPath("$.length()").value(1));
        mockMvc.perform(get("/api/assets/{id}", etf)).andExpect(jsonPath("$.trades.length()").value(1));

        save("reconcile", body.formatted(depot, "0", etf, "15"));
        mockMvc.perform(get("/api/bank-accounts/{id}/balances", depot)).andExpect(jsonPath("$.length()").value(2));
        mockMvc.perform(get("/api/wealth"))
                .andExpect(jsonPath("$.depotList[0].value").value(1500.00))
                .andExpect(jsonPath("$.depotList[0].cost").value(1500.00))
                .andExpect(jsonPath("$.depotList[0].cash").value(0.00));
        mockMvc.perform(get("/api/wealth/history").param("period", "MAX")).andExpect(jsonPath("$.performance").value(0.00));
    }

    @Test
    void reconcilingAfterZeroUnitsTakesTheLastAveragePrice() throws Exception {
        save("holdings", holdings(today.minusDays(3), "null", line(etf, "10", "100", "null")));
        save("holdings", holdings(today, "null", line(etf, "0", "null", "null")));
        save("reconcile", "{\"depots\": [{\"accountId\": %d, \"holdings\": [{\"assetId\": %d, \"units\": 4}]}]}".formatted(depot, etf));

        mockMvc.perform(get("/api/assets/{id}", etf)).andExpect(jsonPath("$.position.cost").value(400.00));
    }

    @Test
    void amountsBeyondWhatCanBeStoredAreRefused() throws Exception {
        send("holdings", holdings(today, "null", line(etf, "10000000000", "10000000", "null"))).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("depots[0].holdings[0].units"));
        String trade = "{\"assetId\": %d, \"kind\": \"%s\", \"date\": \"%s\", \"units\": %s, \"price\": %s, \"depotAccountId\": %d, \"accountId\": %s}";
        for (String kind : List.of("BUY", "HOLDING")) {
            mockMvc.perform(post("/api/security-trades").contentType(MediaType.APPLICATION_JSON)
                            .content(trade.formatted(etf, kind, today, "10000000000", "10000000", depot, "null")))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value("units"));
        }
        // The booking of the money side holds less than the trade
        mockMvc.perform(post("/api/security-trades").contentType(MediaType.APPLICATION_JSON)
                        .content(trade.formatted(etf, "BUY", today, "100000", "100000", depot, depot)))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value("units"));
        mockMvc.perform(post("/api/assets").contentType(MediaType.APPLICATION_JSON).content("""
                        {"name": "Fonds A", "assetClass": "ETF", "sri": 4, "depotAccountId": %d, "openingUnits": 10000000000,
                         "openingPrice": 10000000}""".formatted(depot)))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value("openingUnits"));

        save("holdings", holdings(today, "null", line(etf, "10", "10000000", "null")));
        send("reconcile", "{\"depots\": [{\"accountId\": %d, \"holdings\": [{\"assetId\": %d, \"units\": 10000000000}]}]}"
                .formatted(depot, etf)).andExpect(status().isBadRequest());
    }

    // R71, R74: a sale on the day of the holding belongs to it, so a later save may not take the holding away
    @Test
    void savingUnchangedAfterASaleOnTheSameDayChangesNothing() throws Exception {
        level("TRADES");
        save("holdings", holdings(today, "0", line(etf, "10", "50", "71.7")));
        trade(etf, "SELL", today, "5", "50", true);
        trade(etf, "BUY", today, "1", "60", true);
        List<String> before = numbersOfToday();
        String trades = read("/api/assets/" + etf);

        level("TOTAL");
        level("TRADES");
        saveHoldingsUnchanged(today);
        saveHoldingsUnchanged(today);

        assertThat(numbersOfToday()).isEqualTo(before);
        assertThat(JsonPath.<List<Object>>read(read("/api/assets/" + etf), "$.trades"))
                .isEqualTo(JsonPath.<List<Object>>read(trades, "$.trades"));
    }

    // R72: another number of units sets the holding after the sale; what the sale brought stays
    @Test
    void correctingTheUnitsAfterASaleKeepsTheSale() throws Exception {
        save("holdings", holdings(today, "0", line(etf, "10", "50", "50")));
        trade(etf, "SELL", today, "5", "70", true);
        for (String units : List.of("4", "6")) {
            save("holdings", holdings(today, "350", line(etf, units, "50", "70")));
            mockMvc.perform(get("/api/assets/{id}", etf))
                    .andExpect(jsonPath("$.position.units").value(Integer.parseInt(units)))
                    .andExpect(jsonPath("$.position.realized").value(100.0))
                    .andExpect(jsonPath("$.trades.length()").value(3));
        }
    }
}
