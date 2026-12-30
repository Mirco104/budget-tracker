package io.github.mirco104.budget.wealth.quote;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import io.github.mirco104.budget.TestUsers;
import io.github.mirco104.budget.user.User;
import io.github.mirco104.budget.user.UserService;
import io.github.mirco104.budget.wealth.AssetClass;
import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.context.WebApplicationContext;

/** AP 39d: an automatic asset takes its price from a quote source; a price by hand still counts (R61, section 28.5). */
@SpringBootTest
@Transactional
@Import(QuoteSourceTest.FakeSourceConfig.class)
class QuoteSourceTest {

    /** A fictional free source for crypto; nothing leaves the test. */
    static final String LONG_KEY = "FAKE:" + "a".repeat(60);
    static final String TOO_LONG_KEY = "FAKE:" + "b".repeat(130);

    static class FakeSource implements QuoteSource {
        final Map<String, BigDecimal> prices = new HashMap<>(Map.of("FAKE:coin-a", new BigDecimal("50"),
                LONG_KEY, new BigDecimal("3"), TOO_LONG_KEY, new BigDecimal("4")));
        int calls;
        boolean askedInTransaction;

        @Override
        public String name() {
            return "Testquelle";
        }

        @Override
        public boolean supports(AssetClass assetClass) {
            return assetClass == AssetClass.CRYPTO;
        }

        @Override
        public String keyFor(String isin, String symbol) {
            if ("coinb".equalsIgnoreCase(symbol)) {
                return "FAKE:coin-b"; // known, but without a price
            }
            return "coina".equalsIgnoreCase(symbol) ? "FAKE:coin-a" : null;
        }

        @Override
        public boolean owns(String key) {
            return key.startsWith("FAKE:");
        }

        @Override
        public List<QuoteHit> search(String query) {
            if ("lang".equals(query)) {
                return List.of(new QuoteHit(LONG_KEY, "Langer Coin", "LANG", null), new QuoteHit(TOO_LONG_KEY, "Zu lang", "ZL", null));
            }
            return Stream.of(new QuoteHit("FAKE:coin-a", "Coin A", "COINA", null),
                            new QuoteHit("FAKE:coin-b", "Coin B", "COINB", null))
                    .filter(h -> h.name().toLowerCase().contains(query.toLowerCase()))
                    .toList();
        }

        @Override
        public Map<String, BigDecimal> latest(Set<String> keys) {
            calls++;
            askedInTransaction |= TransactionSynchronizationManager.isActualTransactionActive();
            Map<String, BigDecimal> found = new HashMap<>(prices);
            found.keySet().retainAll(keys);
            return found;
        }
    }

    @TestConfiguration
    static class FakeSourceConfig {
        @Bean
        FakeSource fakeSource() {
            return new FakeSource();
        }
    }

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private UserService userService;

    @Autowired
    private QuoteJob quoteJob;

    @Autowired
    private FakeSource source;

    @Autowired
    private org.springframework.jdbc.core.JdbcTemplate jdbc;

    private MockMvc mockMvc;
    private long depot;

    @BeforeEach
    void signIn() throws Exception {
        User user = TestUsers.create(userService, "person-z@example.test");
        mockMvc = TestUsers.mockMvcFor(context, user);
        String created = mockMvc.perform(post("/api/bank-accounts").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\": \"Depot A\", \"role\": \"DEPOT\"}"))
                .andReturn().getResponse().getContentAsString();
        depot = ((Number) JsonPath.read(created, "$.id")).longValue();
    }

    private String asset(String symbol, String assetClass, String isin) {
        return ("{\"name\": \"X\", \"symbol\": %s, \"isin\": %s, \"assetClass\": \"%s\", \"sri\": 7, \"priceMode\": \"AUTO\", "
                + "\"depotAccountId\": %d, \"openingUnits\": 2, \"openingPrice\": 40}")
                .formatted(symbol == null ? "null" : "\"" + symbol + "\"", isin == null ? "null" : "\"" + isin + "\"",
                        assetClass, depot);
    }

    @Test
    void anAutomaticAssetGetsItsPriceAndTheDailyJobUpdatesIt() throws Exception {
        mockMvc.perform(get("/api/quote-sources"))
                .andExpect(jsonPath("$.sources[0]").value("Testquelle"))
                .andExpect(jsonPath("$.crypto").value(true))
                .andExpect(jsonPath("$.securities").value(false));
        String created = mockMvc.perform(post("/api/assets").contentType(MediaType.APPLICATION_JSON)
                        .content(asset("coina", "CRYPTO", null)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.position.value").value(100.00))
                .andReturn().getResponse().getContentAsString();
        long id = ((Number) JsonPath.read(created, "$.position.id")).longValue();

        source.prices.put("FAKE:coin-a", new BigDecimal("60"));
        quoteJob.run();
        mockMvc.perform(get("/api/assets/{id}", id)).andExpect(jsonPath("$.position.value").value(120.00));

        // R61: a price by hand on the same day wins
        mockMvc.perform(post("/api/assets/{id}/prices", id).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"date\": \"%s\", \"price\": 55}".formatted(java.time.LocalDate.now(java.time.ZoneId.of("Europe/Berlin")))))
                .andExpect(jsonPath("$.position.value").value(110.00));
    }

    @Test
    void theSearchListsHitsWithTodaysPriceAndTheLookupConfirmsAPrice() throws Exception {
        source.calls = 0;
        mockMvc.perform(get("/api/quotes/search").param("assetClass", "CRYPTO").param("q", "coin"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].key").value("FAKE:coin-a"))
                .andExpect(jsonPath("$[0].name").value("Coin A"))
                .andExpect(jsonPath("$[0].symbol").value("COINA"))
                .andExpect(jsonPath("$[0].price").value(50))
                .andExpect(jsonPath("$[1].price").doesNotExist());
        // the prices of all hits come from one request to the source
        org.assertj.core.api.Assertions.assertThat(source.calls).isEqualTo(1);
        mockMvc.perform(get("/api/quotes/search").param("assetClass", "CRYPTO").param("q", "c"))
                .andExpect(jsonPath("$.length()").value(0));
        mockMvc.perform(get("/api/quotes/search").param("assetClass", "ETF").param("q", "coin"))
                .andExpect(jsonPath("$.length()").value(0));

        mockMvc.perform(get("/api/quotes/lookup").param("key", "FAKE:coin-a"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.source").value("Testquelle"))
                .andExpect(jsonPath("$.price").value(50))
                .andExpect(jsonPath("$.date").value(java.time.LocalDate.now(java.time.ZoneId.of("Europe/Berlin")).toString()));
        // the price of the search is used again
        org.assertj.core.api.Assertions.assertThat(source.calls).isEqualTo(1);
        mockMvc.perform(get("/api/quotes/lookup").param("key", "FAKE:coin-b"))
                .andExpect(status().isNotFound());
    }

    @Test
    void aHitWithALongKeyKeepsTheSearchWorking() throws Exception {
        mockMvc.perform(get("/api/quotes/search").param("assetClass", "CRYPTO").param("q", "lang"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].price").value(3))
                .andExpect(jsonPath("$[1].price").value(4));
        mockMvc.perform(post("/api/assets").contentType(MediaType.APPLICATION_JSON)
                        .content(("{\"name\": \"Langer Coin\", \"assetClass\": \"CRYPTO\", \"sri\": 7, \"priceMode\": \"AUTO\", "
                                + "\"sourceKey\": \"%s\", \"depotAccountId\": %d, \"openingUnits\": 2, \"openingPrice\": 2}")
                                .formatted(LONG_KEY, depot)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.position.value").value(6.00));
    }

    @Test
    void anAutomaticAssetTakesTheChosenHitAndIsSavedOnlyWithAPrice() throws Exception {
        mockMvc.perform(post("/api/assets").contentType(MediaType.APPLICATION_JSON)
                        .content(("{\"name\": \"Coin A\", \"assetClass\": \"CRYPTO\", \"sri\": 7, \"priceMode\": \"AUTO\", "
                                + "\"sourceKey\": \"FAKE:coin-a\", \"depotAccountId\": %d, \"openingUnits\": 2, \"openingPrice\": 40}")
                                .formatted(depot)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.position.value").value(100.00));

        // Decision 126: the source knows the coin but has no price, so nothing is saved
        mockMvc.perform(post("/api/assets").contentType(MediaType.APPLICATION_JSON).content(asset("coinb", "CRYPTO", null)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("priceMode"));
        mockMvc.perform(get("/api/assets")).andExpect(jsonPath("$.length()").value(1));
    }

    @Test
    void withoutAFreeSourceAnAssetHasPricesByHandOnly() throws Exception {
        mockMvc.perform(post("/api/assets").contentType(MediaType.APPLICATION_JSON)
                        .content(asset(null, "ETF", "IE00B4L5Y983")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("priceMode"));
        mockMvc.perform(post("/api/assets").contentType(MediaType.APPLICATION_JSON)
                        .content(asset("unknown", "CRYPTO", null)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("priceMode"));
        mockMvc.perform(put("/api/assets/{id}", 999999).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\": \"X\", \"assetClass\": \"ETF\", \"sri\": 4, \"sriSource\": \"OWN\", \"priceMode\": \"MANUAL\", \"depotAccountId\": %d}"
                                .formatted(depot)))
                .andExpect(status().isNotFound());
    }

    // Decision 233: a slow source must not hold a connection to the database
    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void theSourceIsAskedOutsideOfATransaction() throws Exception {
        try {
            source.askedInTransaction = false;
            source.calls = 0;
            mockMvc.perform(get("/api/quotes/search").param("assetClass", "CRYPTO").param("q", "coin")).andExpect(status().isOk());
            jdbc.update("delete from quotes where source_key like 'FAKE:%'");
            mockMvc.perform(get("/api/quotes/lookup").param("key", "FAKE:coin-a")).andExpect(status().isOk());
            jdbc.update("delete from quotes where source_key like 'FAKE:%'");
            mockMvc.perform(post("/api/assets").contentType(MediaType.APPLICATION_JSON).content(asset("coina", "CRYPTO", null)))
                    .andExpect(status().isCreated());
            quoteJob.run();
            org.assertj.core.api.Assertions.assertThat(source.calls).isEqualTo(4);
            org.assertj.core.api.Assertions.assertThat(source.askedInTransaction).isFalse();
        } finally {
            mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete("/api/account")
                    .contentType(MediaType.APPLICATION_JSON).content("{\"password\": \"" + TestUsers.PASSWORD + "\"}"))
                    .andExpect(status().isNoContent());
            jdbc.update("delete from quotes where source_key like 'FAKE:%'");
        }
    }
}
