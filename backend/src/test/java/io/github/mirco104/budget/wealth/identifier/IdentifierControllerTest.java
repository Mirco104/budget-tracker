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
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.context.WebApplicationContext;

/** Decision 131: R108: GET /api/identifiers/search offers assets; nothing leaves the test. */
@SpringBootTest
@Transactional
// The service keeps answers and counts questions
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_EACH_TEST_METHOD)
@Import(IdentifierControllerTest.FakeFigiConfig.class)
class IdentifierControllerTest {

    private static final String SEARCH = "/api/identifiers/search";

    /** A fictional OpenFIGI that knows a few codes, limits one of them and answers another with a web page. */
    static class FakeFigi extends OpenFigiClient {
        final List<String> asked = new ArrayList<>();

        @Override
        public List<Hit> ask(Kind kind, String code) {
            asked.add(kind + ":" + code);
            return switch (code) {
                case "IE00B4L5Y983", "A0RPWH", "AAA", "WELT" ->
                        List.of(new Hit("ANLAGE A", "AAA", "ETP", "Mutual Fund", "Equity"));
                case "716460" -> throw new HttpClientErrorException(HttpStatus.TOO_MANY_REQUESTS);
                case "840400" -> parse("<html>not JSON</html>");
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
    void offersNameClassAndCode() throws Exception {
        mockMvc.perform(get(SEARCH).param("code", " ie00b4l5y983 "))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].name").value("ANLAGE A"))
                .andExpect(jsonPath("$[0].assetClass").value("ETF"))
                .andExpect(jsonPath("$[0].code").value("IE00B4L5Y983"));
        mockMvc.perform(get(SEARCH).param("code", "aaa")).andExpect(jsonPath("$[0].code").value("AAA"));
        mockMvc.perform(get(SEARCH).param("name", "Welt")).andExpect(jsonPath("$[0].code").value("AAA"));
        assertThat(figi.asked).containsExactly("ISIN:IE00B4L5Y983", "TICKER:AAA", "NAME:WELT");
    }

    @Test
    void asksOnlyOnceForTheSameText() throws Exception {
        for (String code : List.of("A0RPWH", "a0rpwh", "DE0007164600", "DE0007164600")) {
            mockMvc.perform(get(SEARCH).param("code", code)).andExpect(status().isOk());
        }
        assertThat(figi.asked).containsExactly("WKN:A0RPWH", "ISIN:DE0007164600");
    }

    @Test
    void isEmptyWithoutAMatchAndAsksNothingForAnIncompleteCode() throws Exception {
        mockMvc.perform(get(SEARCH).param("code", "ZZZZ99")).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
        for (String code : List.of("IE00B4L5Y", "IE00B4L5Y984", "A", "")) {
            mockMvc.perform(get(SEARCH).param("code", code)).andExpect(status().isNoContent());
        }
        mockMvc.perform(get(SEARCH).param("name", "We")).andExpect(status().isNoContent());
        assertThat(figi.asked).containsExactly("WKN:ZZZZ99");
        // looks like a WKN, but the user is still typing an ISIN
        mockMvc.perform(get(SEARCH).param("code", "IE00B4")).andExpect(status().isNoContent());
    }

    @Test
    void refusesATextThatIsTooLong() throws Exception {
        mockMvc.perform(get(SEARCH).param("code", "A".repeat(21))).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Die Eingaben sind ungültig."));
        mockMvc.perform(get(SEARCH).param("name", "a".repeat(101))).andExpect(status().isBadRequest());
        mockMvc.perform(get(SEARCH).param("name", "a".repeat(100))).andExpect(status().isOk());
        assertThat(figi.asked).hasSize(1);
    }

    @Test
    void asksWithoutUmlauts() throws Exception {
        mockMvc.perform(get(SEARCH).param("name", "Münchener")).andExpect(status().isOk());
        assertThat(figi.asked).containsExactly("NAME:MUENCHENER");
    }

    @Test
    void saysWhenOpenFigiDoesNotAnswer() throws Exception {
        mockMvc.perform(get(SEARCH).param("code", "716460")).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.detail").value("Die Suche ist gerade nicht möglich."));
        mockMvc.perform(get(SEARCH).param("code", "840400")).andExpect(status().isServiceUnavailable());
        // a failure is not kept
        mockMvc.perform(get(SEARCH).param("code", "716460")).andExpect(status().isServiceUnavailable());
        assertThat(figi.asked).containsExactly("WKN:716460", "WKN:840400", "WKN:716460");
    }

    @Test
    void staysBelowTheLimitOfTheSearch() throws Exception {
        for (int i = 0; i < 5; i++) {
            mockMvc.perform(get(SEARCH).param("name", "Fonds " + i)).andExpect(status().isOk());
        }
        mockMvc.perform(get(SEARCH).param("name", "Fonds 5")).andExpect(status().isServiceUnavailable());
        assertThat(figi.asked).hasSize(5);
        // a known answer and a code still work
        mockMvc.perform(get(SEARCH).param("name", "Fonds 1")).andExpect(status().isOk());
        mockMvc.perform(get(SEARCH).param("code", "AAA")).andExpect(status().isOk());
    }
}
