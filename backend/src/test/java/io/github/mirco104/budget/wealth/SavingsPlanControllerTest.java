package io.github.mirco104.budget.wealth;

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

/** AP 39f: a savings plan with its split, confirmed and skipped runs (R65, F5) and the one-time investment. */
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

    private long id(String json, String path) {
        return ((Number) JsonPath.read(json, path)).longValue();
    }

    private String body(org.springframework.test.web.servlet.RequestBuilder request) throws Exception {
        return mockMvc.perform(request).andReturn().getResponse().getContentAsString();
    }

    @BeforeEach
    void setUp() throws Exception {
        User user = TestUsers.create(userService, "person-u@example.test");
        mockMvc = TestUsers.mockMvcFor(context, user);
        month = YearMonth.from(LocalDate.now(clock));
        long depot = id(body(post("/api/bank-accounts").contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\": \"Depot A\", \"role\": \"DEPOT\"}")), "$.id");
        etf = id(body(post("/api/assets").contentType(MediaType.APPLICATION_JSON).content(
                "{\"name\": \"Welt-ETF\", \"isin\": \"IE00B4L5Y983\", \"assetClass\": \"ETF\", \"sri\": 4, \"depotAccountId\": %d, \"openingUnits\": 1, \"openingPrice\": 100}"
                        .formatted(depot))), "$.position.id");
        bond = id(body(post("/api/assets").contentType(MediaType.APPLICATION_JSON).content(
                "{\"name\": \"Anleihe-ETF\", \"isin\": \"IE00B3F81R35\", \"assetClass\": \"BOND\", \"sri\": 2, \"depotAccountId\": %d, \"openingUnits\": 1, \"openingPrice\": 50}"
                        .formatted(depot))), "$.position.id");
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
}
