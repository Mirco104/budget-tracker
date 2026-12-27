package io.github.mirco104.budget.wealth;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import io.github.mirco104.budget.TestUsers;
import io.github.mirco104.budget.category.CategoryRepository;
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

/** AP 39h: allowance and exemption orders with the estimate per bank (R67). */
@SpringBootTest
@Transactional
class TaxControllerTest {

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private UserService userService;

    @Autowired
    private CategoryRepository categoryRepository;

    @Autowired
    private Clock clock;

    private MockMvc mockMvc;
    private int year;
    private long bankA;
    private long bankB;

    private long bank(String name) throws Exception {
        return ((Number) JsonPath.read(mockMvc.perform(post("/api/banks").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\": \"%s\"}".formatted(name)))
                .andReturn().getResponse().getContentAsString(), "$.id")).longValue();
    }

    @BeforeEach
    void setUp() throws Exception {
        User user = TestUsers.create(userService, "person-s@example.test");
        mockMvc = TestUsers.mockMvcFor(context, user);
        LocalDate today = LocalDate.now(clock);
        year = today.getYear();
        long depot = ((Number) JsonPath.read(mockMvc.perform(post("/api/bank-accounts").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\": \"Depot A\", \"role\": \"DEPOT\"}"))
                .andReturn().getResponse().getContentAsString(), "$.id")).longValue();
        bankA = bank("Bank A");
        bankB = bank("Bank B");
        mockMvc.perform(put("/api/bank-accounts/{id}", depot).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\": \"Depot A\", \"archived\": false, \"defaultAccount\": false, \"bankId\": %d}"
                                .formatted(bankA)))
                .andExpect(jsonPath("$.bank").value("Bank A"));
        long asset = ((Number) JsonPath.read(mockMvc.perform(post("/api/assets").contentType(MediaType.APPLICATION_JSON).content(
                        "{\"name\": \"Welt-ETF\", \"isin\": \"IE00B4L5Y983\", \"assetClass\": \"ETF\", \"sri\": 4, \"depotAccountId\": %d, \"openingUnits\": 10, \"openingPrice\": 100, \"openingDate\": \"%s\"}"
                                .formatted(depot, LocalDate.of(year - 1, 6, 1))))
                .andReturn().getResponse().getContentAsString(), "$.position.id")).longValue();
        // A sale of 5 at 116 is a gain of 80, interest on the depot account 120
        mockMvc.perform(post("/api/security-trades").contentType(MediaType.APPLICATION_JSON).content(
                        "{\"assetId\": %d, \"kind\": \"SELL\", \"date\": \"%s\", \"units\": 5, \"price\": 116, \"fee\": 0, \"depotAccountId\": %d, \"accountId\": %d}"
                                .formatted(asset, today, depot, depot)))
                .andExpect(status().isCreated());
        long category = categoryRepository.findAllByOwner(user).stream().findFirst().orElseThrow().getId();
        mockMvc.perform(post("/api/transactions").contentType(MediaType.APPLICATION_JSON).content(
                        "{\"amount\": 120, \"description\": \"Zinsen\", \"date\": \"%s\", \"accountId\": %d, \"categoryId\": %d}"
                                .formatted(today, depot, category)))
                .andExpect(status().isCreated());
    }

    @Test
    void theEstimateUntilTheBrokerValueReplacesIt() throws Exception {
        mockMvc.perform(get("/api/tax/{year}", year))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.allowance").value(1000.00))
                .andExpect(jsonPath("$.banks.length()").value(1))
                .andExpect(jsonPath("$.banks[0].bankId").value(bankA))
                .andExpect(jsonPath("$.banks[0].bank").value("Bank A"))
                .andExpect(jsonPath("$.banks[0].estimate").value(200.00))
                .andExpect(jsonPath("$.banks[0].fromBroker").value(false));

        mockMvc.perform(put("/api/tax/{year}", year).contentType(MediaType.APPLICATION_JSON).content("""
                        {"allowance": 1000, "orders": [{"bankId": %d, "amount": 400, "brokerUsed": 450, "brokerDate": "%s-11-30"},
                         {"bankId": %d, "amount": 700}]}""".formatted(bankA, year, bankB)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.banks[0].used").value(450.00))
                .andExpect(jsonPath("$.banks[0].aboveOrder").value(true))
                .andExpect(jsonPath("$.orders").value(1100.00))
                .andExpect(jsonPath("$.aboveAllowance").value(true))
                // Decision 129: a bank with an order has a row without an account
                .andExpect(jsonPath("$.banks[1].bank").value("Bank B"));
        // Renaming the bank renames its row; a bank in use cannot be deleted
        mockMvc.perform(put("/api/banks/{id}", bankB).contentType(MediaType.APPLICATION_JSON).content("{\"name\": \"Bank C\"}"))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/tax/{year}", year)).andExpect(jsonPath("$.banks[1].bank").value("Bank C"));
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete("/api/banks/{id}", bankB))
                .andExpect(status().isConflict());
    }

    @Test
    void aBrokerValueNeedsItsDate() throws Exception {
        mockMvc.perform(put("/api/tax/{year}", year).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"allowance\": 1000, \"orders\": [{\"bankId\": %d, \"brokerUsed\": 10}]}".formatted(bankA)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("orders"));
    }

    @Test
    void anOrderForAnUnknownBankIsInvalid() throws Exception {
        mockMvc.perform(put("/api/tax/{year}", year).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"allowance\": 1000, \"orders\": [{\"bankId\": 999999, \"amount\": 10}]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("orders"));
    }
}
