package io.github.mirco104.budget.wealth;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import io.github.mirco104.budget.TestUsers;
import io.github.mirco104.budget.user.UserService;
import java.time.Clock;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.context.WebApplicationContext;

/** R74: saving the states is all or nothing; without a transaction around the test, as in production. Own database. */
@SpringBootTest(properties = "spring.datasource.url="
        + "jdbc:h2:mem:depot-state-rollback;DB_CLOSE_DELAY=-1;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH")
@DirtiesContext
class DepotStateRollbackTest {

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private UserService userService;

    @Autowired
    private Clock clock;

    @Test
    void anErrorInOneDepotSavesNothing() throws Exception {
        MockMvc mockMvc = TestUsers.mockMvcFor(context, TestUsers.create(userService, "person-r@example.test"));
        String today = LocalDate.now(clock).toString();
        int depot = JsonPath.read(mockMvc.perform(post("/api/bank-accounts").contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\": \"Depot A\", \"role\": \"DEPOT\"}")).andReturn().getResponse().getContentAsString(), "$.id");
        int etf = JsonPath.read(mockMvc.perform(post("/api/assets").contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\": \"Welt-ETF\", \"assetClass\": \"ETF\", \"sri\": 4}")).andReturn().getResponse()
                .getContentAsString(), "$.position.id");
        String good = "{\"accountId\": %d, \"cash\": 10, \"holdings\": [{\"assetId\": %d, \"units\": 1, \"averagePrice\": 5, \"price\": 6}]}"
                .formatted(depot, etf);

        mockMvc.perform(put("/api/depots/state/holdings").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"date\": \"%s\", \"level\": \"TRADES\", \"depots\": [%s, {\"accountId\": 999999, \"holdings\": []}]}"
                                .formatted(today, good)))
                .andExpect(status().isBadRequest());
        mockMvc.perform(put("/api/depots/state/totals").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"date\": \"%s\", \"depots\": [{\"accountId\": %d, \"total\": 5}, {\"accountId\": 999999, \"total\": 5}]}"
                                .formatted(today, depot)))
                .andExpect(status().isBadRequest());

        mockMvc.perform(get("/api/depots/state"))
                .andExpect(jsonPath("$.depots[0].holdings").isEmpty())
                .andExpect(jsonPath("$.depots[0].cash").value(0.00))
                .andExpect(jsonPath("$.depots[0].total").isEmpty());
        mockMvc.perform(get("/api/auth/me")).andExpect(jsonPath("$.wealthLevel").value("HOLDINGS"));

        mockMvc.perform(put("/api/depots/state/holdings").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"date\": \"%s\", \"depots\": [%s]}".formatted(today, good)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.depots[0].holdings[0].price").value(6));
    }

    @Test
    void anErrorWhileReconcilingSavesNothing() throws Exception {
        MockMvc mockMvc = TestUsers.mockMvcFor(context, TestUsers.create(userService, "person-q@example.test"));
        int depot = JsonPath.read(mockMvc.perform(post("/api/bank-accounts").contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\": \"Depot A\", \"role\": \"DEPOT\"}")).andReturn().getResponse().getContentAsString(), "$.id");
        int etf = JsonPath.read(mockMvc.perform(post("/api/assets").contentType(MediaType.APPLICATION_JSON)
                .content(("{\"name\": \"Welt-ETF\", \"assetClass\": \"ETF\", \"sri\": 4, \"depotAccountId\": %d, "
                        + "\"openingUnits\": 10, \"openingPrice\": 100}").formatted(depot))).andReturn().getResponse()
                .getContentAsString(), "$.position.id");

        mockMvc.perform(put("/api/depots/state/reconcile").contentType(MediaType.APPLICATION_JSON)
                        .content(("{\"depots\": [{\"accountId\": %d, \"cash\": 50, \"holdings\": [{\"assetId\": %d, \"units\": 12}]}, "
                                + "{\"accountId\": 999999, \"holdings\": []}]}").formatted(depot, etf)))
                .andExpect(status().isBadRequest());

        mockMvc.perform(get("/api/depots/state"))
                .andExpect(jsonPath("$.depots[0].holdings[0].units").value(10))
                .andExpect(jsonPath("$.depots[0].cash").value(0.00));
        mockMvc.perform(get("/api/bank-accounts/{id}/balances", depot)).andExpect(jsonPath("$").isEmpty());
    }
}
