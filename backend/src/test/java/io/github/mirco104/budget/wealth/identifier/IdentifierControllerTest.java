package io.github.mirco104.budget.wealth.identifier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.github.mirco104.budget.TestUsers;
import io.github.mirco104.budget.user.User;
import io.github.mirco104.budget.user.UserService;
import io.github.mirco104.budget.wealth.identifier.FigiMatch.Hit;
import io.github.mirco104.budget.wealth.identifier.FigiMatch.Kind;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.context.WebApplicationContext;

/** Decision 129: GET /api/identifiers/lookup proposes name, class and ticker; nothing leaves the test. */
@SpringBootTest
@Transactional
@Import(IdentifierControllerTest.FakeFigiConfig.class)
class IdentifierControllerTest {

    /** A fictional OpenFIGI that knows one ISIN and one WKN, and limits a third code. */
    static class FakeFigi extends OpenFigiClient {
        final List<String> asked = new ArrayList<>();

        @Override
        public List<Hit> map(Kind kind, String code) {
            asked.add(kind + ":" + code);
            return switch (code) {
                case "IE00B4L5Y983", "A0RPWH" -> List.of(new Hit("ANLAGE A", "AAA", "NA", "ETP", "Mutual Fund", "Equity"),
                        new Hit("ANLAGE A", "EUNL", "GR", "ETP", "Mutual Fund", "Equity"));
                case "716460" -> throw new HttpClientErrorException(HttpStatus.TOO_MANY_REQUESTS);
                default -> List.of();
            };
        }
    }

    @TestConfiguration
    static class FakeFigiConfig {
        @Bean
        FakeFigi fakeFigi() {
            return new FakeFigi();
        }
    }

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private UserService userService;

    @Autowired
    private FakeFigi figi;

    private MockMvc mockMvc;

    @BeforeEach
    void signIn() {
        User user = TestUsers.create(userService, "person-y@example.test");
        mockMvc = TestUsers.mockMvcFor(context, user);
        figi.asked.clear();
    }

    @Test
    void proposesNameClassAndTickerForAnIsinOrWkn() throws Exception {
        mockMvc.perform(get("/api/identifiers/lookup").param("code", " ie00b4l5y983 "))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("ANLAGE A"))
                .andExpect(jsonPath("$.assetClass").value("ETF"))
                .andExpect(jsonPath("$.ticker").value("EUNL"));
        mockMvc.perform(get("/api/identifiers/lookup").param("code", "A0RPWH"))
                .andExpect(jsonPath("$.ticker").value("EUNL"));
        assertThat(figi.asked).containsExactly("ISIN:IE00B4L5Y983", "WKN:A0RPWH");
    }

    @Test
    void noProposalWithoutMatchOnFailureOrForOtherCodes() throws Exception {
        mockMvc.perform(get("/api/identifiers/lookup").param("code", "DE0007164600")).andExpect(status().isNoContent());
        mockMvc.perform(get("/api/identifiers/lookup").param("code", "716460")).andExpect(status().isNoContent());
        mockMvc.perform(get("/api/identifiers/lookup").param("code", "EUNL")).andExpect(status().isNoContent());
        // only ISIN and WKN are asked; a symbol never leaves the app
        assertThat(figi.asked).containsExactly("ISIN:DE0007164600", "WKN:716460");
    }
}
