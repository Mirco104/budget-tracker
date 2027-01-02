package io.github.mirco104.budget.bankaccount;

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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

/** Decision 130 (R67): a bank is an entry of its own per user, chosen on the account. */
@SpringBootTest
@Transactional
class BankControllerTest {

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private UserService userService;

    private MockMvc mockMvc;
    private MockMvc other;

    @BeforeEach
    void setUp() {
        User user = TestUsers.create(userService, "person-bank-a@example.test");
        mockMvc = TestUsers.mockMvcFor(context, user);
        other = TestUsers.mockMvcFor(context, TestUsers.create(userService, "person-bank-b@example.test"));
    }

    private ResultActions create(MockMvc mvc, String name) throws Exception {
        return mvc.perform(post("/api/banks").contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\": \"%s\"}".formatted(name)));
    }

    private long id(ResultActions result) throws Exception {
        return ((Number) JsonPath.read(result.andReturn().getResponse().getContentAsString(), "$.id")).longValue();
    }

    @Test
    void aNameIsUniquePerUserCaseIgnored() throws Exception {
        long bank = id(create(mockMvc, " Bank A ").andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value("Bank A"))
                .andExpect(jsonPath("$.used").value(false)));
        // The same name in another spelling is the existing bank, which the app then chooses
        create(mockMvc, "bank a").andExpect(status().isConflict()).andExpect(jsonPath("$.existingId").value(bank));
        // Another user has banks of their own
        create(other, "Bank A").andExpect(status().isCreated());
        create(mockMvc, "").andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value("name"));
        create(mockMvc, "Bank B");

        mockMvc.perform(get("/api/banks"))
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].name").value("Bank A"))
                .andExpect(jsonPath("$[1].name").value("Bank B"));
    }

    // R112: short name and color, until they are chosen by the name and the order of creation
    @Test
    void aBankHasAShortNameAndAColor() throws Exception {
        long bank = id(create(mockMvc, "Bank A").andExpect(jsonPath("$.shortName").value("BA"))
                .andExpect(jsonPath("$.color").value(0)));
        create(mockMvc, "Musterbank").andExpect(jsonPath("$.shortName").value("MU")).andExpect(jsonPath("$.color").value(1));
        create(other, "Bank A").andExpect(jsonPath("$.color").value(0));

        change(bank, "{\"name\": \"Bank A\", \"shortName\": \"xyz\", \"color\": 4}").andExpect(status().isOk())
                .andExpect(jsonPath("$.shortName").value("xyz")).andExpect(jsonPath("$.color").value(4));
        // The tax page only renames: both stay; an empty short name goes by the name again
        change(bank, "{\"name\": \"Neue Bank\"}").andExpect(jsonPath("$.shortName").value("xyz"))
                .andExpect(jsonPath("$.color").value(4));
        change(bank, "{\"name\": \"Neue Bank\", \"shortName\": \"\"}").andExpect(jsonPath("$.shortName").value("NB"));
        // One that goes by the name anyway follows the next name
        change(bank, "{\"name\": \"Neue Bank\", \"shortName\": \"NB\"}");
        mockMvc.perform(get("/api/banks")).andExpect(jsonPath("$[1].shortName").value("NB"));
        change(bank, "{\"name\": \"Andere Bank\"}").andExpect(jsonPath("$.shortName").value("AB"));

        change(bank, "{\"name\": \"A\", \"shortName\": \"ABCD\"}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("shortName"));
        change(bank, "{\"name\": \"A\", \"color\": 6}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("color"));
    }

    private ResultActions change(long bank, String body) throws Exception {
        return mockMvc.perform(put("/api/banks/{id}", bank).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    // R113: null goes by the kind of the account
    @Test
    void anAccountKeepsTheChosenIcon() throws Exception {
        long account = id(mockMvc.perform(post("/api/bank-accounts").contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\": \"Bargeld\", \"icon\": \"CASH\"}")).andExpect(jsonPath("$.icon").value("CASH")));
        mockMvc.perform(get("/api/accounts"))
                .andExpect(jsonPath("$[0].accounts[?(@.id == %d)].icon".formatted(account)).value("CASH"));
        String update = "{\"name\": \"Bargeld\", \"archived\": false, \"defaultAccount\": false, \"icon\": %s}";
        mockMvc.perform(put("/api/bank-accounts/{id}", account).contentType(MediaType.APPLICATION_JSON)
                .content(update.formatted("null"))).andExpect(jsonPath("$.icon").isEmpty());
        mockMvc.perform(put("/api/bank-accounts/{id}", account).contentType(MediaType.APPLICATION_JSON)
                .content(update.formatted("\"LOGO\""))).andExpect(status().isBadRequest());
    }

    @Test
    void renameAndDelete() throws Exception {
        long bank = id(create(mockMvc, "Bank A"));
        long second = id(create(mockMvc, "Bank B"));
        mockMvc.perform(put("/api/banks/{id}", bank).contentType(MediaType.APPLICATION_JSON).content("{\"name\": \"BANK b\"}"))
                .andExpect(status().isConflict());
        mockMvc.perform(put("/api/banks/{id}", bank).contentType(MediaType.APPLICATION_JSON).content("{\"name\": \"Bank C\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Bank C"));
        // Another user's bank in the URL is 404
        other.perform(put("/api/banks/{id}", bank).contentType(MediaType.APPLICATION_JSON).content("{\"name\": \"X\"}"))
                .andExpect(status().isNotFound());
        other.perform(delete("/api/banks/{id}", bank)).andExpect(status().isNotFound());

        // A bank of an account is in use and cannot be deleted
        long account = id(mockMvc.perform(post("/api/bank-accounts").contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\": \"Depot A\", \"role\": \"DEPOT\", \"bankId\": %d}".formatted(bank))));
        mockMvc.perform(get("/api/banks")).andExpect(jsonPath("$[1].used").value(true));
        mockMvc.perform(get("/api/accounts")).andExpect(jsonPath("$..bank").value(org.hamcrest.Matchers.hasItem("Bank C")));
        mockMvc.perform(delete("/api/banks/{id}", bank)).andExpect(status().isConflict());
        mockMvc.perform(delete("/api/banks/{id}", second)).andExpect(status().isNoContent());

        // Another user's bank on an account is 400; without bankId the account has none
        long foreign = id(create(other, "Bank X"));
        mockMvc.perform(put("/api/bank-accounts/{id}", account).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\": \"Depot A\", \"archived\": false, \"defaultAccount\": false, \"bankId\": %d}".formatted(foreign)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("bankId"));
        mockMvc.perform(put("/api/bank-accounts/{id}", account).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\": \"Depot A\", \"archived\": false, \"defaultAccount\": false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.bankId").doesNotExist());
        mockMvc.perform(delete("/api/banks/{id}", bank)).andExpect(status().isNoContent());
    }

    /** Decision 130: a typed bank comes with the account, both or none. */
    @Test
    void anAccountBringsItsNewBank() throws Exception {
        long account = id(mockMvc.perform(post("/api/bank-accounts").contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\": \"Depot A\", \"newBank\": \" Bank A \"}"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.bank").value("Bank A")));
        // Another spelling is the existing bank
        mockMvc.perform(put("/api/bank-accounts/{id}", account).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\": \"Depot A\", \"archived\": false, \"defaultAccount\": false, \"newBank\": \"BANK a\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.bank").value("Bank A"));
        // The account fails (its name is taken), so there is no new bank
        mockMvc.perform(post("/api/bank-accounts").contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\": \"depot a\", \"newBank\": \"Bank Z\"}")).andExpect(status().isConflict());
        mockMvc.perform(post("/api/bank-accounts").contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\": \"Depot B\", \"newBank\": \"%s\"}".formatted("x".repeat(51)))).andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/banks")).andExpect(jsonPath("$.length()").value(1));
    }
}
