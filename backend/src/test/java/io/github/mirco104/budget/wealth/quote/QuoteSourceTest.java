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
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

/** AP 39d: an automatic asset takes its price from a quote source; a price by hand still counts (R61, section 28.5). */
@SpringBootTest
@Transactional
@Import(QuoteSourceTest.FakeSourceConfig.class)
class QuoteSourceTest {

    /** A fictional free source for crypto; nothing leaves the test. */
    static class FakeSource implements QuoteSource {
        final Map<String, BigDecimal> prices = new HashMap<>(Map.of("FAKE:coin-a", new BigDecimal("50")));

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
            return "coina".equalsIgnoreCase(symbol) ? "FAKE:coin-a" : null;
        }

        @Override
        public Map<String, BigDecimal> latest(Set<String> keys) {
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
                        .content("{\"date\": \"%s\", \"price\": 55}".formatted(java.time.LocalDate.now())))
                .andExpect(jsonPath("$.position.value").value(110.00));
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
}
