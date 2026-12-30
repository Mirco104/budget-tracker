package io.github.mirco104.budget.wealth.quote;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import io.github.mirco104.budget.TestUsers;
import io.github.mirco104.budget.user.User;
import io.github.mirco104.budget.user.UserService;
import io.github.mirco104.budget.wealth.Valuation.Price;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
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

/** Decision 128: the history of a coin is loaded once, before the first price of the quote source. */
@SpringBootTest
@Transactional
@Import({QuoteSourceTest.FakeSourceConfig.class, QuoteHistoryTest.FakeHistoryConfig.class})
class QuoteHistoryTest {

    /** A fictional exchange that knows COINA only; nothing leaves the test. */
    static class FakeHistory implements HistorySource {
        final List<String> asked = new ArrayList<>();

        @Override
        public String name() {
            return "Testbörse";
        }

        @Override
        public String origin() {
            return "TESTBOERSE";
        }

        @Override
        public Optional<History> history(String symbol) {
            asked.add(symbol);
            if (!"COINA".equalsIgnoreCase(symbol)) {
                return Optional.empty();
            }
            LocalDate today = LocalDate.now(ZoneId.of("Europe/Berlin"));
            List<Price> daily = new ArrayList<>();
            for (int i = 10; i >= 0; i--) {
                daily.add(new Price(today.minusDays(i), new BigDecimal("48")));
            }
            List<Price> weekly = List.of(new Price(today.minusYears(3), new BigDecimal("10")),
                    new Price(today.minusYears(12), new BigDecimal("1")));
            return Optional.of(new History("COINAEUR", daily, weekly));
        }
    }

    @TestConfiguration
    static class FakeHistoryConfig {
        @Bean
        FakeHistory fakeHistory() {
            return new FakeHistory();
        }
    }

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private UserService userService;

    @Autowired
    private QuoteHistoryService historyService;

    @Autowired
    private QuoteHistoryRepository historyRepository;

    @Autowired
    private QuoteSourceTest.FakeSource source;

    @Autowired
    private FakeHistory history;

    private MockMvc mockMvc;
    private long depot;

    @BeforeEach
    void signIn() throws Exception {
        User user = TestUsers.create(userService, "person-y@example.test");
        mockMvc = TestUsers.mockMvcFor(context, user);
        String created = mockMvc.perform(post("/api/bank-accounts").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\": \"Depot A\", \"role\": \"DEPOT\"}"))
                .andReturn().getResponse().getContentAsString();
        depot = ((Number) JsonPath.read(created, "$.id")).longValue();
        history.asked.clear();
    }

    private long coin(String name, String symbol, String key) throws Exception {
        String created = mockMvc.perform(post("/api/assets").contentType(MediaType.APPLICATION_JSON)
                        .content(("{\"name\": \"%s\", \"symbol\": \"%s\", \"assetClass\": \"CRYPTO\", \"sri\": 7, "
                                + "\"priceMode\": \"AUTO\", \"sourceKey\": \"%s\", \"depotAccountId\": %d, "
                                + "\"openingUnits\": 2, \"openingPrice\": 40}").formatted(name, symbol, key, depot)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(created, "$.position.id")).longValue();
    }

    @Test
    void theHistoryIsLoadedOnceBeforeTheFirstPriceOfTheSource() throws Exception {
        long id = coin("Coin A", "COINA", "FAKE:coin-a");
        LocalDate today = LocalDate.now(ZoneId.of("Europe/Berlin"));

        historyService.loadPending();

        assertThat(historyRepository.findById("FAKE:coin-a")).get()
                .extracting(QuoteHistory::getStatus, QuoteHistory::getPair)
                .containsExactly(QuoteHistory.Status.LOADED, "COINAEUR");
        // ten daily prices before today, one weekly price before them; older than ten years is left out
        mockMvc.perform(get("/api/assets/{id}", id))
                .andExpect(jsonPath("$.quotes.length()").value(12))
                .andExpect(jsonPath("$.quotes[0].date").value(today.minusYears(3).toString()))
                .andExpect(jsonPath("$.quotes[0].history").value("Testbörse"))
                .andExpect(jsonPath("$.quotes[10].date").value(today.minusDays(1).toString()))
                .andExpect(jsonPath("$.quotes[10].price").value(48))
                .andExpect(jsonPath("$.quotes[11].date").value(today.toString()))
                .andExpect(jsonPath("$.quotes[11].price").value(50))
                .andExpect(jsonPath("$.quotes[11].history").doesNotExist())
                // the value of today still comes from the quote source
                .andExpect(jsonPath("$.position.value").value(100.00));

        // a second run asks nothing
        historyService.loadPending();
        assertThat(history.asked).containsExactly("COINA");

        // R61: a price by hand wins on its day, only for its own user
        mockMvc.perform(post("/api/assets/{id}/prices", id).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"date\": \"%s\", \"price\": 55}".formatted(today.minusDays(1))))
                .andExpect(status().is2xxSuccessful());
        mockMvc.perform(get("/api/assets/{id}", id))
                .andExpect(jsonPath("$.quotes.length()").value(12))
                .andExpect(jsonPath("$.quotes[10].price").value(55))
                .andExpect(jsonPath("$.quotes[10].history").doesNotExist());
        User other = TestUsers.create(userService, "person-x@example.test");
        MockMvc otherMvc = TestUsers.mockMvcFor(context, other);
        String otherDepot = otherMvc.perform(post("/api/bank-accounts").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\": \"Depot B\", \"role\": \"DEPOT\"}"))
                .andReturn().getResponse().getContentAsString();
        String created = otherMvc.perform(post("/api/assets").contentType(MediaType.APPLICATION_JSON)
                        .content(("{\"name\": \"Coin A\", \"symbol\": \"COINA\", \"assetClass\": \"CRYPTO\", \"sri\": 7, "
                                + "\"priceMode\": \"AUTO\", \"sourceKey\": \"FAKE:coin-a\", \"depotAccountId\": %d, "
                                + "\"openingUnits\": 1, \"openingPrice\": 40}")
                                .formatted(((Number) JsonPath.read(otherDepot, "$.id")).longValue())))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        otherMvc.perform(get("/api/assets/{id}", ((Number) JsonPath.read(created, "$.position.id")).longValue()))
                .andExpect(jsonPath("$.quotes.length()").value(12))
                .andExpect(jsonPath("$.quotes[10].price").value(48))
                .andExpect(jsonPath("$.quotes[10].history").value("Testbörse"));
    }

    @Test
    void aCoinTheExchangeDoesNotKnowIsMarkedAndNotAskedAgain() throws Exception {
        source.prices.put("FAKE:coin-c", new BigDecimal("7"));
        long id = coin("Coin C", "COINC", "FAKE:coin-c");

        historyService.loadPending();
        historyService.loadPending();

        assertThat(historyRepository.findById("FAKE:coin-c")).get()
                .extracting(QuoteHistory::getStatus).isEqualTo(QuoteHistory.Status.NONE);
        assertThat(history.asked).containsExactly("COINC");
        mockMvc.perform(get("/api/assets/{id}", id)).andExpect(jsonPath("$.quotes.length()").value(1));
        source.prices.remove("FAKE:coin-c");
    }

    @Test
    void theAttributionNamesTheHistorySource() throws Exception {
        mockMvc.perform(get("/api/quote-sources"))
                .andExpect(jsonPath("$.sources[0]").value("Testquelle"))
                .andExpect(jsonPath("$.history[0]").value("Testbörse"));
    }
}
