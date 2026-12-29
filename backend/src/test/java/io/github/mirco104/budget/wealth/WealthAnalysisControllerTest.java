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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

/** AP 39e: allocation with a saved selection (R64, F4), history and return of a period (R62, R63). */
@SpringBootTest
@Transactional
class WealthAnalysisControllerTest {

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private UserService userService;

    @Autowired
    private Clock clock;

    private MockMvc mockMvc;
    private LocalDate today;
    private long depotId;
    private long etf;
    private long house;

    @BeforeEach
    void setUp() throws Exception {
        User user = TestUsers.create(userService, "person-v@example.test");
        mockMvc = TestUsers.mockMvcFor(context, user);
        today = LocalDate.now(clock);
        String depot = mockMvc.perform(post("/api/bank-accounts").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\": \"Depot A\", \"role\": \"DEPOT\"}"))
                .andReturn().getResponse().getContentAsString();
        depotId = ((Number) JsonPath.read(depot, "$.id")).longValue();
        etf = asset("Welt-ETF", "IE00B4L5Y983", "ETF", 4, depotId, "60", today.minusMonths(2));
        asset("Anleihe-ETF", "IE00B3F81R35", "BOND", 2, depotId, "40", today.minusMonths(2));
        String created = mockMvc.perform(post("/api/wealth-items").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"kind\": \"REAL\", \"name\": \"Wohnung\", \"itemClass\": \"PROPERTY\", \"value\": 100000}"))
                .andReturn().getResponse().getContentAsString();
        house = ((Number) JsonPath.read(created, "$.id")).longValue();
    }

    private long asset(String name, String isin, String assetClass, Integer sri, long depot, String price, LocalDate date)
            throws Exception {
        String created = mockMvc.perform(post("/api/assets").contentType(MediaType.APPLICATION_JSON)
                        .content(("{\"name\": \"%s\", \"isin\": \"%s\", \"assetClass\": \"%s\", \"sri\": %d, \"depotAccountId\": %d, "
                                + "\"openingUnits\": 10, \"openingPrice\": %s, \"openingDate\": \"%s\"}")
                                .formatted(name, isin, assetClass, sri, depot, price, date)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(created, "$.position.id")).longValue();
    }

    @Test
    void withoutASavedSelectionRealAssetsAreLeftOut() throws Exception {
        mockMvc.perform(get("/api/wealth/allocation").param("by", "CLASS"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1000.00))
                .andExpect(jsonPath("$.groups[0].label").value("ETF"))
                .andExpect(jsonPath("$.groups[0].share").value(60.00))
                .andExpect(jsonPath("$.groups[2].label").value("Konten"))
                .andExpect(jsonPath("$.groups[3].label").value("Immobilie"))
                .andExpect(jsonPath("$.groups[3].selected").value(false))
                .andExpect(jsonPath("$.excluded[0]").value("R:" + house));
    }

    // Decision 141
    @Test
    void anAssetWithoutARiskClassHasItsOwnGroup() throws Exception {
        asset("Fonds B", "IE00BK5BQT80", "FUND", null, depotId, "20", today);
        mockMvc.perform(get("/api/wealth/allocation").param("by", "RISK"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.groups[?(@.key == 'N')].label").value("Ohne Risikoklasse"))
                .andExpect(jsonPath("$.groups[?(@.key == 'N')].value").value(200.00));
    }

    @Test
    void theSavedSelectionHoldsForAllocationAndHistory() throws Exception {
        mockMvc.perform(put("/api/settings/allocation").param("by", "RISK").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"excluded\": [\"A:%d\"]}".formatted(etf)))
                .andExpect(jsonPath("$.groups[0].label").value("Sachwerte"))
                .andExpect(jsonPath("$.total").value(100400.00));

        mockMvc.perform(get("/api/wealth/history").param("period", "M1"))
                .andExpect(jsonPath("$.points[*].value", org.hamcrest.Matchers.hasItem(100400.0)))
                .andExpect(jsonPath("$.performance").value(0.00));

        mockMvc.perform(put("/api/settings/allocation").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"excluded\": [\"X:1\"]}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void aDebtOfAnUnselectedRealAssetIsNotTakenOff() throws Exception {
        mockMvc.perform(post("/api/wealth-items").contentType(MediaType.APPLICATION_JSON)
                .content("{\"kind\": \"DEBT\", \"name\": \"Baukredit\", \"itemClass\": \"LOAN\", \"value\": 80000, \"linkedItemId\": %d}"
                        .formatted(house)))
                .andExpect(status().isCreated());

        // Without a saved selection the flat is unselected, and so is its loan
        mockMvc.perform(get("/api/wealth/history").param("period", "M1").param("subtractDebts", "true"))
                .andExpect(jsonPath("$.points[*].value", org.hamcrest.Matchers.hasItem(1000.0)));

        mockMvc.perform(put("/api/settings/allocation").contentType(MediaType.APPLICATION_JSON).content("{\"excluded\": []}"));
        mockMvc.perform(get("/api/wealth/history").param("period", "M1").param("subtractDebts", "true"))
                .andExpect(jsonPath("$.points[*].value", org.hamcrest.Matchers.hasItem(21000.0)));
    }

    @Test
    void aPriceRiseIsPerformanceOfThePeriod() throws Exception {
        mockMvc.perform(post("/api/assets/{id}/prices", etf).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"date\": \"%s\", \"price\": 66}".formatted(today)))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/wealth/history").param("period", "M1"))
                .andExpect(jsonPath("$.performance").value(60.00))
                .andExpect(jsonPath("$.returnRate").value(6.00))
                .andExpect(jsonPath("$.points[0].paidIn").value(1000.00));
    }

    @Test
    void theReturnCoversTheWholeSelectionWithRealAssets() throws Exception {
        // Decision 129 (R62): the flat had 100.000 two months ago and 101.000 today; with it selected its gain counts
        mockMvc.perform(post("/api/wealth-items/{id}/values", house).contentType(MediaType.APPLICATION_JSON)
                .content("{\"date\": \"%s\", \"amount\": 100000}".formatted(today.minusMonths(2))));
        mockMvc.perform(post("/api/wealth-items/{id}/values", house).contentType(MediaType.APPLICATION_JSON)
                .content("{\"date\": \"%s\", \"amount\": 101000}".formatted(today)));
        mockMvc.perform(put("/api/settings/allocation").contentType(MediaType.APPLICATION_JSON).content("{\"excluded\": []}"));

        // 1.000 € gain on a start of 100.000 + 1.000 (the two ETFs) = 0,99 %
        mockMvc.perform(get("/api/wealth/history").param("period", "M1"))
                .andExpect(jsonPath("$.performance").value(1000.00))
                .andExpect(jsonPath("$.returnRate").value(0.99));
    }

    @Test
    void anAccountBelowZeroIsNamedAsNotIncluded() throws Exception {
        String created = mockMvc.perform(post("/api/bank-accounts").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\": \"Konto B\", \"role\": \"EVERYDAY\"}"))
                .andReturn().getResponse().getContentAsString();
        long account = ((Number) JsonPath.read(created, "$.id")).longValue();
        mockMvc.perform(post("/api/bank-accounts/{id}/balances", account).contentType(MediaType.APPLICATION_JSON)
                .content("{\"date\": \"%s\", \"amount\": -120.5}".formatted(today)))
                .andExpect(status().is2xxSuccessful());

        // Decision 133 (R64): total 1.000 € and −120,50 € are the net worth without the unselected flat
        mockMvc.perform(get("/api/wealth/allocation").param("by", "PLACE"))
                .andExpect(jsonPath("$.total").value(1000.00))
                .andExpect(jsonPath("$.groups[0].share").value(100.00))
                .andExpect(jsonPath("$.notIncluded.length()").value(1))
                .andExpect(jsonPath("$.notIncluded[0].label").value("Konto B"))
                .andExpect(jsonPath("$.notIncluded[0].value").value(-120.50));

        mockMvc.perform(put("/api/settings/allocation").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"excluded\": [\"K:%d\"]}".formatted(account)))
                .andExpect(jsonPath("$.notIncluded").isEmpty());
    }

    @Test
    void accountsWithoutMoneyAreListedByRoleAndCanBeUnselected() throws Exception {
        // R86: the depot account and the everyday account have 0 €, each with its role
        String allocation = mockMvc.perform(get("/api/wealth/allocation"))
                .andExpect(jsonPath("$.sold").isEmpty())
                .andExpect(jsonPath("$.groups[?(@.key == 'K')].items.length()").value(2))
                .andExpect(jsonPath("$.groups[?(@.key == 'K')].items[?(@.role == 'DEPOT')].label").value("Depot A"))
                .andExpect(jsonPath("$.groups[?(@.key == 'K')].items[?(@.role == 'EVERYDAY')].value").value(0.0))
                .andReturn().getResponse().getContentAsString();
        java.util.List<String> keys = new java.util.ArrayList<>(
                JsonPath.<java.util.List<String>>read(allocation, "$.groups[?(@.key == 'K')].items[*].key"));
        keys.addAll(JsonPath.<java.util.List<String>>read(allocation, "$.groups[?(@.key != 'K')].items[*].key"));
        mockMvc.perform(post("/api/wealth-items").contentType(MediaType.APPLICATION_JSON)
                .content("{\"kind\": \"DEBT\", \"name\": \"Kredit\", \"itemClass\": \"LOAN\", \"value\": 5000}"));

        // One account of 0 € left: a history, and the debt counts
        mockMvc.perform(put("/api/settings/allocation").contentType(MediaType.APPLICATION_JSON)
                .content("{\"excluded\": [%s]}".formatted(json(keys.subList(1, keys.size())))));
        mockMvc.perform(get("/api/wealth/history").param("subtractDebts", "true"))
                .andExpect(jsonPath("$.points[-1:].value").value(-5000.0));

        // Nothing left: no points, no debts
        mockMvc.perform(put("/api/settings/allocation").contentType(MediaType.APPLICATION_JSON)
                .content("{\"excluded\": [%s]}".formatted(json(keys))));
        mockMvc.perform(get("/api/wealth/history").param("subtractDebts", "true"))
                .andExpect(jsonPath("$.points").isEmpty())
                .andExpect(jsonPath("$.performance").value(0.00))
                .andExpect(jsonPath("$.returnRate").isEmpty());
    }

    @Test
    void theCashOfADepotIsInItsDepotByPlace() throws Exception {
        mockMvc.perform(post("/api/bank-accounts/{id}/balances", depotId).contentType(MediaType.APPLICATION_JSON)
                .content("{\"date\": \"%s\", \"amount\": 200}".formatted(today))).andExpect(status().is2xxSuccessful());

        // 10 × 60 + 10 × 40 + 200 € cash
        mockMvc.perform(get("/api/wealth/allocation").param("by", "PLACE"))
                .andExpect(jsonPath("$.groups[0].label").value("Depot A"))
                .andExpect(jsonPath("$.groups[0].value").value(1200.00))
                .andExpect(jsonPath("$.groups[0].items[2].label").value("Guthaben Depot A"))
                .andExpect(jsonPath("$.groups[?(@.key == 'K:%d')]".formatted(depotId)).isEmpty());
    }

    @Test
    void aSoldAssetIsListedWithTheDayOfItsSale() throws Exception {
        LocalDate sale = today.minusMonths(1);
        mockMvc.perform(post("/api/security-trades").contentType(MediaType.APPLICATION_JSON).content(
                        "{\"assetId\": %d, \"kind\": \"SELL\", \"date\": \"%s\", \"units\": 10, \"price\": 70, \"depotAccountId\": %d}"
                                .formatted(etf, sale, depotId)))
                .andExpect(status().is2xxSuccessful());

        mockMvc.perform(get("/api/wealth/allocation"))
                .andExpect(jsonPath("$.sold.length()").value(1))
                .andExpect(jsonPath("$.sold[0].label").value("Welt-ETF"))
                .andExpect(jsonPath("$.sold[0].date").value(sale.toString()));
    }

    @Test
    void anAssetBoughtAndSoldOnOneDayHasThatDay() throws Exception {
        // Sold before, then bought and sold again today
        long share = asset("Aktie C", "DE0007164600", "STOCK", 5, depotId, "20", today.minusMonths(2));
        trade(share, "SELL", today.minusMonths(1));
        trade(share, "BUY", today);
        trade(share, "SELL", today);

        mockMvc.perform(get("/api/wealth/allocation"))
                .andExpect(jsonPath("$.sold[0].label").value("Aktie C"))
                .andExpect(jsonPath("$.sold[0].date").value(today.toString()));
    }

    private void trade(long asset, String kind, LocalDate date) throws Exception {
        mockMvc.perform(post("/api/security-trades").contentType(MediaType.APPLICATION_JSON).content(
                        "{\"assetId\": %d, \"kind\": \"%s\", \"date\": \"%s\", \"units\": 10, \"price\": 20, \"depotAccountId\": %d}"
                                .formatted(asset, kind, date, depotId)))
                .andExpect(status().is2xxSuccessful());
    }

    @Test
    void aSoldAssetCanBeDeletedWithItsTrades() throws Exception {
        trade(etf, "SELL", today);

        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete("/api/assets/{id}", etf))
                .andExpect(status().isNoContent());
        mockMvc.perform(get("/api/wealth/allocation")).andExpect(jsonPath("$.sold").isEmpty());
    }

    private static String json(java.util.List<String> keys) {
        return keys.stream().map(k -> "\"" + k + "\"").collect(java.util.stream.Collectors.joining(","));
    }
}
