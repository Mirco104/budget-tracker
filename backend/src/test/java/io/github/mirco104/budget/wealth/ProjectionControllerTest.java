package io.github.mirco104.budget.wealth;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import io.github.mirco104.budget.TestUsers;
import io.github.mirco104.budget.user.User;
import io.github.mirco104.budget.user.UserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

/** AP 39g: the forecast with suggestions, own assumptions and goals (R66). */
@SpringBootTest
@Transactional
class ProjectionControllerTest {

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private UserService userService;

    private MockMvc mockMvc;
    private long etf;
    private long depot;

    @Autowired
    private java.time.Clock clock;

    @BeforeEach
    void setUp() throws Exception {
        User user = TestUsers.create(userService, "person-t@example.test");
        mockMvc = TestUsers.mockMvcFor(context, user);
        String account = mockMvc.perform(post("/api/bank-accounts").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\": \"Depot A\", \"role\": \"DEPOT\"}"))
                .andReturn().getResponse().getContentAsString();
        depot = ((Number) JsonPath.read(account, "$.id")).longValue();
        String asset = mockMvc.perform(post("/api/assets").contentType(MediaType.APPLICATION_JSON).content(
                        "{\"name\": \"Welt-ETF\", \"isin\": \"IE00B4L5Y983\", \"assetClass\": \"ETF\", \"sri\": 4, \"depotAccountId\": %d, \"openingUnits\": 100, \"openingPrice\": 100}"
                                .formatted(depot)))
                .andReturn().getResponse().getContentAsString();
        etf = ((Number) JsonPath.read(asset, "$.position.id")).longValue();
        mockMvc.perform(post("/api/wealth-items").contentType(MediaType.APPLICATION_JSON)
                .content("{\"kind\": \"REAL\", \"name\": \"Wohnung\", \"itemClass\": \"PROPERTY\", \"value\": 100000}"));
    }

    @Test
    void withoutPriceHistoryFivePercentAndRealAssetsUnticked() throws Exception {
        mockMvc.perform(post("/api/projection").contentType(MediaType.APPLICATION_JSON).content("{\"years\": 1}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].suggestion").value(5.00))
                .andExpect(jsonPath("$.items[0].fallback").value(true))
                .andExpect(jsonPath("$.items[1].selected").value(false))
                .andExpect(jsonPath("$.start").value(10000.00))
                .andExpect(jsonPath("$.wealthRate").value(5.00))
                .andExpect(jsonPath("$.years[1].total").value(10500.00));
    }

    @Test
    void ownAssumptionsAndGoals() throws Exception {
        mockMvc.perform(post("/api/projection").contentType(MediaType.APPLICATION_JSON).content("""
                        {"years": 10, "items": [{"key": "A:%d", "rate": 0}], "monthly": 1000, "planRate": 0,
                         "wish": 30000, "incomePerMonth": 100}""".formatted(etf)))
                .andExpect(jsonPath("$.wealthRate").value(0.00))
                .andExpect(jsonPath("$.years[2].total").value(34000.00))
                .andExpect(jsonPath("$.wishYear").value(2))
                // Without a return of the wealth there is no wealth needed
                .andExpect(jsonPath("$.needed").doesNotExist());

        mockMvc.perform(post("/api/projection").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"startWithWealth\": false, \"years\": 60}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void withATotalValuePerDepotASavingsPlanCountsWithoutASplit() throws Exception {
        mockMvc.perform(put("/api/account/wealth-level").contentType(MediaType.APPLICATION_JSON).content("{\"level\": \"TOTAL\"}"))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/savings-plans").contentType(MediaType.APPLICATION_JSON).content("""
                        {"name": "Sparplan Depot", "amount": 200, "rhythmUnit": "MONTH", "rhythmCount": 1, "anchorDate": "%s",
                         "depotAccountId": %d}""".formatted(java.time.YearMonth.now(clock).atDay(1), depot)))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/projection").contentType(MediaType.APPLICATION_JSON).content("{\"years\": 1}"))
                .andExpect(jsonPath("$.monthlySuggestion").value(200.00))
                .andExpect(jsonPath("$.planRate").value(5.00));
    }

    @Test
    void anAssetShowsWhatTheSavingsPlansPutIntoItPerMonth() throws Exception {
        // R66 (mockup): a quarterly rate of 300 with 150 into the ETF is 50 a month in the column "Sparplan im Monat"
        java.time.YearMonth month = java.time.YearMonth.now(clock);
        mockMvc.perform(post("/api/savings-plans").contentType(MediaType.APPLICATION_JSON).content("""
                        {"name": "Sparplan Welt", "amount": 300, "rhythmUnit": "MONTH", "rhythmCount": 3, "anchorDate": "%s",
                         "depotAccountId": %d, "shares": [{"assetId": %d, "amount": 150}]}""".formatted(month.atDay(1), depot, etf)))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/projection").contentType(MediaType.APPLICATION_JSON).content("{\"years\": 1}"))
                .andExpect(jsonPath("$.items[0].planMonthly").value(50.00))
                .andExpect(jsonPath("$.items[1].planMonthly").doesNotExist())
                .andExpect(jsonPath("$.monthlySuggestion").value(100.00));
    }
}
