package io.github.mirco104.budget.wealth;

import static org.hamcrest.Matchers.hasItem;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

/** AP 39b: assets with opening holding and prices by hand, real assets, debts and the net worth (R55 to R57, R60, R61, R68). */
@SpringBootTest
@Transactional
class WealthControllerTest {

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private UserService userService;

    @Autowired
    private Clock clock;

    private MockMvc mockMvc;
    private LocalDate today;
    private long girokonto;
    private long depot;

    @BeforeEach
    void signIn() throws Exception {
        User user = TestUsers.create(userService, "person-w@example.test");
        mockMvc = TestUsers.mockMvcFor(context, user);
        today = LocalDate.now(clock);
        String accounts = mockMvc.perform(get("/api/bank-accounts")).andReturn().getResponse().getContentAsString();
        girokonto = ((Number) JsonPath.read(accounts, "$[0].id")).longValue();
        depot = createAccount("Depot A", "DEPOT");
    }

    private long createAccount(String name, String role) throws Exception {
        String created = mockMvc.perform(post("/api/bank-accounts").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\": \"%s\", \"role\": \"%s\"}".formatted(name, role)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(created, "$.id")).longValue();
    }

    private long createAsset(String body) throws Exception {
        String created = mockMvc.perform(post("/api/assets").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(created, "$.position.id")).longValue();
    }

    private String etf(String extra) {
        return ("{\"name\": \"Welt-ETF\", \"isin\": \"ie00b4l5y983\", \"assetClass\": \"ETF\", \"sri\": 4, "
                + "\"depotAccountId\": %d%s}").formatted(depot, extra);
    }

    @Test
    void anOpeningHoldingWithAPriceByHandGivesValueAndPerformance() throws Exception {
        long id = createAsset(etf(", \"openingUnits\": 10, \"openingPrice\": 100, \"price\": 110"));

        mockMvc.perform(get("/api/assets/{id}", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.position.isin").value("IE00B4L5Y983"))
                .andExpect(jsonPath("$.position.sriSource").value("KID"))
                .andExpect(jsonPath("$.position.priceMode").value("MANUAL"))
                .andExpect(jsonPath("$.position.cost").value(1000.00))
                .andExpect(jsonPath("$.position.value").value(1100.00))
                .andExpect(jsonPath("$.position.performance").value(100.00))
                .andExpect(jsonPath("$.position.returnRate").value(10.00))
                .andExpect(jsonPath("$.trades[0].kind").value("HOLDING"))
                .andExpect(jsonPath("$.prices[0].price").value(110));
    }

    @Test
    void withoutAPriceTheCostCountsAndIsMarked() throws Exception {
        long id = createAsset(etf(", \"openingUnits\": 2, \"openingPrice\": 50"));

        mockMvc.perform(get("/api/assets/{id}", id))
                .andExpect(jsonPath("$.position.value").value(100.00))
                .andExpect(jsonPath("$.position.priceMissing").value(true));

        mockMvc.perform(post("/api/assets/{id}/prices", id).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"date\": \"%s\", \"price\": 60}".formatted(today)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.position.value").value(120.00))
                .andExpect(jsonPath("$.position.priceMissing").value(false));
    }

    @Test
    void anOpeningHoldingNeedsAnAveragePrice() throws Exception {
        // Decision 126: today's price is no stand-in for the average price any more
        mockMvc.perform(post("/api/assets").contentType(MediaType.APPLICATION_JSON)
                        .content(etf(", \"openingUnits\": 2, \"price\": 50")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("openingPrice"));
    }

    @Test
    void anAssetWithPricesByHandNeedsNoIsinOrSymbol() throws Exception {
        long id = createAsset(("{\"name\": \"Fonds A\", \"assetClass\": \"FUND\", \"sri\": 3, "
                + "\"depotAccountId\": %d, \"openingUnits\": 4, \"openingPrice\": 25}").formatted(depot));

        mockMvc.perform(get("/api/assets/{id}", id))
                .andExpect(jsonPath("$.position.isin").doesNotExist())
                .andExpect(jsonPath("$.position.symbol").doesNotExist())
                .andExpect(jsonPath("$.position.value").value(100.00));
    }

    @Test
    void theIsinOrSymbolCanBeCorrected() throws Exception {
        long id = createAsset(etf(""));
        mockMvc.perform(put("/api/assets/{id}", id).contentType(MediaType.APPLICATION_JSON)
                        .content(("{\"name\": \"Welt-ETF\", \"isin\": \"ie00bk5bqt80\", \"symbol\": \"vwce\", "
                                + "\"assetClass\": \"ETF\", \"sri\": 4, \"sriSource\": \"KID\", \"priceMode\": \"MANUAL\", "
                                + "\"depotAccountId\": %d}").formatted(depot)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.position.isin").value("IE00BK5BQT80"))
                .andExpect(jsonPath("$.position.symbol").value("VWCE"));
    }

    @Test
    void aHoldingLivesInADepot() throws Exception {
        mockMvc.perform(post("/api/assets").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\": \"X\", \"isin\": \"IE00B4L5Y983\", \"assetClass\": \"ETF\", \"sri\": 4, "
                                + "\"depotAccountId\": %d, \"openingUnits\": 1, \"openingPrice\": 10}".formatted(girokonto)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("depotAccountId"));
        // Decision 127: without a holding an asset needs no depot
        createAsset("{\"name\": \"Y\", \"assetClass\": \"FUND\", \"sri\": 4}");
    }

    @Test
    void theSameAssetLivesInTwoDepots() throws Exception {
        long other = createAccount("Depot B", "DEPOT");
        long id = createAsset(etf(", \"openingUnits\": 10, \"openingPrice\": 100, \"price\": 120"));
        mockMvc.perform(post("/api/security-trades").contentType(MediaType.APPLICATION_JSON)
                        .content(("{\"assetId\": %d, \"kind\": \"BUY\", \"date\": \"%s\", \"units\": 2, \"price\": 110, "
                                + "\"fee\": 0, \"depotAccountId\": %d}").formatted(id, today, other)))
                .andExpect(status().isCreated());

        mockMvc.perform(get("/api/assets"))
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].units").value(12))
                .andExpect(jsonPath("$[0].value").value(1440.00))
                .andExpect(jsonPath("$[0].depots.length()").value(2))
                .andExpect(jsonPath("$[0].depots[1].depotAccountId").value(other))
                .andExpect(jsonPath("$[0].depots[1].units").value(2));
        mockMvc.perform(get("/api/wealth"))
                .andExpect(jsonPath("$.depotList[?(@.name == 'Depot B')].positions[0].position.units", hasItem(2)))
                .andExpect(jsonPath("$.depotList[?(@.name == 'Depot B')].value", hasItem(240.00)));
        // A sale checks the holding of its depot
        mockMvc.perform(post("/api/security-trades").contentType(MediaType.APPLICATION_JSON)
                        .content(("{\"assetId\": %d, \"kind\": \"SELL\", \"date\": \"%s\", \"units\": 3, \"price\": 110, "
                                + "\"fee\": 0, \"depotAccountId\": %d}").formatted(id, today, other)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("units"));
    }

    @Test
    void aSecondAssetWithTheSameIsinIsTheExistingOne() throws Exception {
        long id = createAsset(etf(""));
        mockMvc.perform(post("/api/assets").contentType(MediaType.APPLICATION_JSON).content(etf("")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.existingId").value(id));
    }

    @Test
    void cryptoHasAnOwnSriAndTheKidValueIsTheWayBack() throws Exception {
        long coin = createAsset(("{\"name\": \"Coin\", \"symbol\": \"btc\", \"assetClass\": \"CRYPTO\", \"sri\": 7, "
                + "\"depotAccountId\": %d}").formatted(depot));
        mockMvc.perform(get("/api/assets/{id}", coin)).andExpect(jsonPath("$.position.sriSource").value("OWN"));

        long id = createAsset(etf(""));
        String update = ("{\"name\": \"Welt-ETF\", \"assetClass\": \"ETF\", \"sri\": 6, \"sriSource\": \"%s\", "
                + "\"priceMode\": \"MANUAL\", \"depotAccountId\": %d}");
        mockMvc.perform(put("/api/assets/{id}", id).contentType(MediaType.APPLICATION_JSON)
                        .content(update.formatted("OWN", depot)))
                .andExpect(jsonPath("$.position.sri").value(6))
                .andExpect(jsonPath("$.position.kidSri").value(4));
        mockMvc.perform(put("/api/assets/{id}", id).contentType(MediaType.APPLICATION_JSON)
                        .content(update.formatted("KID", depot)))
                .andExpect(jsonPath("$.position.sri").value(4))
                .andExpect(jsonPath("$.position.sriSource").value("KID"));
    }

    // Decision 141
    @Test
    void theRiskClassIsOptionalAndCanBeAddedAndTakenAway() throws Exception {
        long id = createAsset("{\"name\": \"Fonds B\", \"assetClass\": \"FUND\"}");
        mockMvc.perform(get("/api/assets/{id}", id))
                .andExpect(jsonPath("$.position.sri").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.position.kidSri").value(org.hamcrest.Matchers.nullValue()));

        String update = "{\"name\": \"Fonds B\", \"assetClass\": \"FUND\", \"sri\": %s, \"sriSource\": \"%s\", "
                + "\"priceMode\": \"MANUAL\"}";
        mockMvc.perform(put("/api/assets/{id}", id).contentType(MediaType.APPLICATION_JSON)
                        .content(update.formatted("null", "KID")))
                .andExpect(status().isBadRequest());
        mockMvc.perform(put("/api/assets/{id}", id).contentType(MediaType.APPLICATION_JSON)
                        .content(update.formatted("3", "KID")))
                .andExpect(jsonPath("$.position.sri").value(3))
                .andExpect(jsonPath("$.position.kidSri").value(3));
        mockMvc.perform(put("/api/assets/{id}", id).contentType(MediaType.APPLICATION_JSON)
                        .content(update.formatted("null", "OWN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.position.sri").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.position.kidSri").value(3));
    }

    @Test
    void theAssetGoesOnlyWithoutHolding() throws Exception {
        long id = createAsset(etf(", \"openingUnits\": 1, \"openingPrice\": 10"));

        mockMvc.perform(delete("/api/assets/{id}", id)).andExpect(status().isConflict());
        // The depot holds an asset, so it cannot be deleted
        mockMvc.perform(delete("/api/bank-accounts/{id}", depot)).andExpect(status().isConflict());

        long trade = ((Number) JsonPath.read(mockMvc.perform(get("/api/assets/{id}", id)).andReturn().getResponse()
                .getContentAsString(), "$.trades[0].id")).longValue();
        mockMvc.perform(delete("/api/assets/{id}/trades/{trade}", id, trade)).andExpect(status().isOk());
        mockMvc.perform(delete("/api/assets/{id}", id)).andExpect(status().isNoContent());
    }

    @Test
    void netWorthIsAccountsPlusDepotsPlusRealAssetsMinusDebts() throws Exception {
        mockMvc.perform(post("/api/bank-accounts/{id}/balances", girokonto).contentType(MediaType.APPLICATION_JSON)
                .content("{\"date\": \"%s\", \"amount\": 0}".formatted(today.minusDays(1)))).andExpect(status().isOk());
        mockMvc.perform(post("/api/transactions").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\": 500, \"description\": \"Start\", \"date\": \"%s\", \"accountId\": %d, \"saving\": false}"
                                .formatted(today, girokonto)))
                .andExpect(status().isCreated());
        createAsset(etf(", \"openingUnits\": 10, \"openingPrice\": 100, \"price\": 120"));
        String house = mockMvc.perform(post("/api/wealth-items").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"kind\": \"REAL\", \"name\": \"Wohnung\", \"itemClass\": \"PROPERTY\", \"value\": 200000}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        long houseId = ((Number) JsonPath.read(house, "$.id")).longValue();
        mockMvc.perform(post("/api/wealth-items").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"kind\": \"DEBT\", \"name\": \"Kredit\", \"itemClass\": \"LOAN\", \"value\": 150000, \"linkedItemId\": %d}"
                                .formatted(houseId)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.linkedItemName").value("Wohnung"));

        mockMvc.perform(get("/api/wealth"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accounts").value(500.00))
                .andExpect(jsonPath("$.depots").value(1200.00))
                .andExpect(jsonPath("$.realAssets").value(200000.00))
                .andExpect(jsonPath("$.debts").value(150000.00))
                .andExpect(jsonPath("$.netWorth").value(51700.00))
                .andExpect(jsonPath("$.depotsPerformance").value(200.00))
                .andExpect(jsonPath("$.depotList[0].name").value("Depot A"))
                .andExpect(jsonPath("$.depotList[0].positions[0].share").value(100.00));
    }

    @Test
    void aNewValueOfARealAssetReplacesTheOldOneFromItsDay() throws Exception {
        String created = mockMvc.perform(post("/api/wealth-items").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"kind\": \"REAL\", \"name\": \"Auto\", \"itemClass\": \"VEHICLE\", \"value\": 20000, \"valueDate\": \"%s\"}"
                                .formatted(today.minusMonths(6))))
                .andReturn().getResponse().getContentAsString();
        long id = ((Number) JsonPath.read(created, "$.id")).longValue();

        mockMvc.perform(post("/api/wealth-items/{id}/values", id).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"date\": \"%s\", \"amount\": 17500}".formatted(today)))
                .andExpect(jsonPath("$.value").value(17500.00))
                .andExpect(jsonPath("$.values.length()").value(2));
        // A debt cannot be a vehicle, a real asset cannot belong to one
        mockMvc.perform(post("/api/wealth-items").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"kind\": \"DEBT\", \"name\": \"X\", \"itemClass\": \"VEHICLE\", \"value\": 1}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void anotherUsersAssetIsNotFound() throws Exception {
        long id = createAsset(etf(""));
        User other = TestUsers.create(userService, "person-x@example.test");
        MockMvc otherMvc = TestUsers.mockMvcFor(context, other);

        otherMvc.perform(get("/api/assets/{id}", id)).andExpect(status().isNotFound());
        otherMvc.perform(post("/api/assets").contentType(MediaType.APPLICATION_JSON)
                        .content(etf(", \"openingUnits\": 1, \"openingPrice\": 10")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("depotAccountId"));
    }
}
