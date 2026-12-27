package io.github.mirco104.budget.wealth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import com.jayway.jsonpath.JsonPath;
import io.github.mirco104.budget.TestUsers;
import io.github.mirco104.budget.user.User;
import io.github.mirco104.budget.user.UserService;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.context.WebApplicationContext;

/**
 * AP 40b (R79, R80, R82) as in production, without a transaction around the test: only then "all or none" shows.
 * Own database, a new user per test.
 */
@SpringBootTest(properties = "spring.datasource.url="
        + "jdbc:h2:mem:savings-plan-flow;DB_CLOSE_DELAY=-1;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH")
@DirtiesContext
class SavingsPlanFlowTest {

    private static int users;

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private UserService userService;

    @Autowired
    private Clock clock;

    @Autowired
    private JdbcTemplate jdbc;

    private User user;
    private MockMvc mockMvc;
    private LocalDate today;
    private long giro;
    private long depot;
    private long etf;
    private long bond;

    @BeforeEach
    void setUp() throws Exception {
        user = TestUsers.create(userService, "person-" + ++users + "@example.test");
        mockMvc = TestUsers.mockMvcFor(context, user);
        today = LocalDate.now(clock);
        giro = number(ok(post("/api/bank-accounts"), "{\"name\": \"Giro\"}"), "$.id");
        depot = number(ok(post("/api/bank-accounts"), "{\"name\": \"Depot A\", \"role\": \"DEPOT\"}"), "$.id");
        etf = asset("Welt-ETF");
        bond = asset("Anleihe-ETF");
    }

    private long asset(String name) throws Exception {
        return number(ok(post("/api/assets"),
                "{\"name\": \"%s\", \"assetClass\": \"ETF\", \"sri\": 4}".formatted(name)), "$.position.id");
    }

    private static long number(String json, String path) {
        return ((Number) JsonPath.read(json, path)).longValue();
    }

    private String send(int status, MockHttpServletRequestBuilder request, String body) throws Exception {
        var response = mockMvc.perform(request.contentType(MediaType.APPLICATION_JSON).content(body)).andReturn().getResponse();
        String text = response.getContentAsString(StandardCharsets.UTF_8);
        assertThat(response.getStatus()).as(text).isEqualTo(status);
        return text;
    }

    private String ok(MockHttpServletRequestBuilder request, String body) throws Exception {
        var response = mockMvc.perform(request.contentType(MediaType.APPLICATION_JSON).content(body)).andReturn().getResponse();
        String text = response.getContentAsString(StandardCharsets.UTF_8);
        assertThat(response.getStatus()).as(text).isBetween(200, 299);
        return text;
    }

    private String read(String url) throws Exception {
        return mockMvc.perform(get(url)).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    private String plan(String extra, String name, int amount, String rhythm, LocalDate anchor, String shares) {
        return """
                {%s "name": "%s", "amount": %d, "rhythmUnit": "%s", "rhythmCount": 1, "anchorDate": "%s",
                 "accountId": %d, "depotAccountId": %d, "shares": [%s]}"""
                .formatted(extra, name, amount, rhythm, anchor, giro, depot, shares);
    }

    private String share(long asset, int amount) {
        return "{\"assetId\": %d, \"amount\": %d}".formatted(asset, amount);
    }

    private String rate(String name, int amount, YearMonth from) throws Exception {
        long goal = number(ok(post("/api/saving-goals"), "{\"name\": \"Ziel %s\", \"targetAmount\": 3000}".formatted(name)), "$.id");
        return JsonPath.read(ok(post("/api/planned-items"), """
                {"name": "%s", "amount": %d, "saving": true, "accountId": %d, "rhythmUnit": "MONTH", "rhythmCount": 1,
                 "anchorDate": "%s", "validFrom": "%s", "entryMode": "MANUAL", "workdaysOnly": true, "savingGoalId": %d}"""
                .formatted(name, amount, giro, from.atDay(1), from, goal)), "$.itemKey");
    }

    private String run(LocalDate date, String state, String buys) {
        return "{\"date\": \"%s\", \"state\": \"%s\", \"buys\": [%s]}".formatted(date, state, buys);
    }

    private String buy(long asset, String units) {
        return "{\"assetId\": %d, \"units\": %s}".formatted(asset, units);
    }

    /** The item version of a month as the planning shows it. */
    private String item(YearMonth month, String key, String field) throws Exception {
        List<Object> found = JsonPath.read(read("/api/plan?month=" + month), "$.items[?(@.itemKey == '%s')].%s".formatted(key, field));
        return String.valueOf(found.getFirst());
    }

    private int trades() {
        return jdbc.queryForObject("select count(*) from security_trades where owner_id = ?", Integer.class, user.getId());
    }

    // --- R79 ---

    @Test
    void eachWeekIsConfirmedOnItsOwnAndDeletingItsLastPurchaseOpensIt() throws Exception {
        LocalDate first = today.minusWeeks(2);
        String created = send(201, post("/api/savings-plans"), plan("\"validFrom\": \"%s\",".formatted(YearMonth.from(first)),
                "Sparplan Woche", 25, "WEEK", first, share(etf, 15) + "," + share(bond, 10)));
        String key = JsonPath.read(created, "$[0].itemKey");
        assertThat(JsonPath.<List<String>>read(created, "$[0].runs[*].date"))
                .containsExactly(today.toString(), today.minusWeeks(1).toString(), first.toString());
        assertThat(JsonPath.<String>read(created, "$[0].nextDate")).isEqualTo(today.plusWeeks(1).toString());

        ok(post("/api/savings-plans/" + key + "/runs"), run(first, "DONE", buy(etf, "0.15") + "," + buy(bond, "0.2")));
        String after = ok(post("/api/savings-plans/" + key + "/runs"), run(today, "SKIPPED", ""));
        assertThat(JsonPath.<List<String>>read(after, "$[0].runs[*].state")).containsExactly("SKIPPED", "OPEN", "DONE");
        send(409, post("/api/savings-plans/" + key + "/runs"), run(first, "SKIPPED", ""));
        send(400, post("/api/savings-plans/" + key + "/runs"), run(first.plusDays(1), "SKIPPED", ""));
        send(400, post("/api/savings-plans/" + key + "/runs"), run(today.plusWeeks(1), "SKIPPED", ""));

        List<Long> bought = jdbc.queryForList("select id from security_trades where owner_id = ? order by id", Long.class, user.getId());
        assertThat(bought).hasSize(2);
        ok(delete("/api/security-trades/" + bought.get(0)), "");
        assertThat(JsonPath.<String>read(read("/api/savings-plans"), "$[0].runs[2].state")).isEqualTo("DONE");
        ok(delete("/api/security-trades/" + bought.get(1)), "");
        assertThat(JsonPath.<String>read(read("/api/savings-plans"), "$[0].runs[2].state")).isEqualTo("OPEN");

        // The other terms keep their answer, and the term can be confirmed again
        ok(post("/api/savings-plans/" + key + "/runs"), run(first, "DONE", buy(etf, "0.15") + "," + buy(bond, "0.2")));
        assertThat(JsonPath.<List<String>>read(read("/api/savings-plans"), "$[0].runs[*].state"))
                .containsExactly("SKIPPED", "OPEN", "DONE");
    }

    @Test
    void aRunWithoutAllUnitsBuysNothing() throws Exception {
        String key = JsonPath.read(send(201, post("/api/savings-plans"),
                plan("", "Sparplan", 200, "MONTH", today, share(etf, 150) + "," + share(bond, 50))), "$[0].itemKey");

        send(400, post("/api/savings-plans/" + key + "/runs"), run(today, "DONE", buy(etf, "1.5")));

        assertThat(trades()).isZero();
        assertThat(JsonPath.<String>read(read("/api/savings-plans"), "$[0].runs[0].state")).isEqualTo("OPEN");
    }

    @Test
    void anAnswerSavedForTheMonthCountsForAllItsTerms() throws Exception {
        YearMonth last = YearMonth.from(today).minusMonths(1);
        String key = JsonPath.read(send(201, post("/api/savings-plans"), plan("\"validFrom\": \"%s\",".formatted(last),
                "Sparplan Woche", 25, "WEEK", last.atDay(1), share(etf, 25))), "$[0].itemKey");
        jdbc.update("insert into savings_plan_runs (owner_id, item_key, run_month, state) values (?, ?, ?, 'DONE')",
                user.getId(), UUID.fromString(key), last.atDay(1));

        String plans = read("/api/savings-plans");

        assertThat(JsonPath.<List<String>>read(plans, "$[0].runs[?(@.date < '%s')].state".formatted(last.plusMonths(1).atDay(1))))
                .hasSizeGreaterThanOrEqualTo(4).containsOnly("DONE");
        String terms = read("/api/terms?from=%s&to=%s".formatted(last.atDay(1), last.atEndOfMonth()));
        assertThat(JsonPath.<List<String>>read(terms, "$[*].status")).hasSizeGreaterThanOrEqualTo(4).containsOnly("FULFILLED");
        assertThat(JsonPath.<List<Boolean>>read(terms, "$[*].open")).containsOnly(true);
    }

    // --- R80 ---

    @Test
    void aSparrateBecomesASavingsPlanAndBackFromTheCurrentMonth() throws Exception {
        YearMonth month = YearMonth.from(today);
        String key = rate("Sparrate", 500, month.minusMonths(2));

        String plans = send(201, post("/api/savings-plans"), plan("\"itemKey\": \"%s\",".formatted(key), "Sparplan ETF", 400,
                "MONTH", month.minusMonths(2).atDay(1), share(etf, 250) + "," + share(bond, 100)));

        assertThat(JsonPath.<String>read(plans, "$[0].name")).isEqualTo("Sparplan ETF");
        assertThat(JsonPath.<Double>read(plans, "$[0].open")).isEqualTo(50);
        assertThat(JsonPath.<String>read(plans, "$[0].depotName")).isEqualTo("Depot A");
        // The months before keep their plan; what the dialog does not show stays
        assertThat(item(month.minusMonths(1), key, "name")).isEqualTo("Sparrate");
        assertThat(item(month.minusMonths(1), key, "depotAccountId")).isEqualTo("null");
        assertThat(item(month, key, "savingGoalName")).isEqualTo("Ziel Sparrate");
        assertThat(item(month, key, "entryMode")).isEqualTo("MANUAL");
        assertThat(item(month, key, "workdaysOnly")).isEqualTo("true");

        String changed = ok(put("/api/savings-plans/" + key), plan("", "Sparplan ETF", 300, "MONTH", month.minusMonths(2).atDay(1),
                share(bond, 300)));
        assertThat(JsonPath.<List<Double>>read(changed, "$[0].split[*].amount")).containsExactly(300.0);
        assertThat(JsonPath.<List<String>>read(changed, "$[*].itemKey")).containsExactly(key);

        assertThat(ok(delete("/api/savings-plans/" + key), "")).isEqualTo("[]");
        assertThat(item(month, key, "name")).isEqualTo("Sparplan ETF");
        assertThat(item(month, key, "depotAccountId")).isEqualTo("null");
        assertThat(JsonPath.<List<String>>read(read("/api/savings-plans/flow"), "$.rateList[*].name")).containsExactly("Sparplan ETF");
    }

    @Test
    void endingASplitKeepsTheMonthsBefore() throws Exception {
        YearMonth month = YearMonth.from(today);
        YearMonth last = month.minusMonths(1);
        String key = JsonPath.read(send(201, post("/api/savings-plans"), plan("\"validFrom\": \"%s\",".formatted(last), "Sparplan",
                100, "MONTH", last.atDay(1), share(etf, 100))), "$[0].itemKey");

        ok(delete("/api/savings-plans/" + key), "");

        String url = "/api/terms?from=%s&to=%s";
        assertThat(JsonPath.<Object>read(read(url.formatted(last.atDay(1), last.atEndOfMonth())), "$[0].run")).isEqualTo("OPEN");
        assertThat(JsonPath.<Object>read(read(url.formatted(month.atDay(1), month.atEndOfMonth())), "$[0].run")).isNull();
        // Saving it without a split ends the split as well, but it stays a savings plan
        ok(post("/api/savings-plans"), plan("\"itemKey\": \"%s\",".formatted(key), "Sparplan", 100, "MONTH", last.atDay(1), ""));
        assertThat(JsonPath.<Double>read(read("/api/savings-plans"), "$[0].open")).isEqualTo(100);
    }

    @Test
    void aSavingsPlanIsSavedAsAWholeOrNotAtAll() throws Exception {
        String key = rate("Sparrate", 500, YearMonth.from(today).minusMonths(1));
        String itemKey = "\"itemKey\": \"%s\",".formatted(key);

        String tooMuch = send(400, post("/api/savings-plans"), plan(itemKey, "Anders", 100, "MONTH", today, share(etf, 101)));
        assertThat(JsonPath.<String>read(tooMuch, "$.errors[0].field")).isEqualTo("shares");
        // The checks of the saving item are those of the planning
        String noName = send(400, post("/api/savings-plans"), plan(itemKey, " ", 100, "MONTH", today, ""));
        assertThat(JsonPath.<String>read(noName, "$.errors[0].message")).isEqualTo("Der Name ist Pflicht.");
        send(400, post("/api/savings-plans"), plan(itemKey, "Anders", 100, "MONTH", today, share(999999, 10)));
        // Without a depot the item is saved first and has to go back again
        String noDepot = send(400, post("/api/savings-plans"), plan("", "Neu", 100, "MONTH", today, share(etf, 10))
                .replace("\"depotAccountId\": " + depot, "\"depotAccountId\": null"));
        assertThat(JsonPath.<String>read(noDepot, "$.errors[0].field")).isEqualTo("depotAccountId");

        assertThat(read("/api/savings-plans")).isEqualTo("[]");
        assertThat(JsonPath.<List<String>>read(read("/api/plan?month=" + YearMonth.from(today)), "$.items[*].name")).containsExactly("Sparrate");
    }

    @Test
    void anotherUsersSparrateIsNotFound() throws Exception {
        String key = rate("Sparrate", 500, YearMonth.from(today));
        mockMvc = TestUsers.mockMvcFor(context, TestUsers.create(userService, "person-" + ++users + "@example.test"));

        send(404, put("/api/savings-plans/" + key), plan("", "Fremd", 100, "MONTH", today, ""));
        send(404, delete("/api/savings-plans/" + key), "");
        String body = send(400, post("/api/savings-plans"), plan("\"itemKey\": \"%s\",".formatted(key), "Fremd", 100, "MONTH", today, ""));
        assertThat(JsonPath.<String>read(body, "$.errors[0].field")).isEqualTo("itemKey");
    }

    // --- R82 ---

    @Test
    void theOneTimeInvestmentBuysAllOrNothing() throws Exception {
        String buys = "{\"depotAccountId\": %d, \"buys\": [{\"assetId\": %d, \"amount\": 400, \"units\": 4}, {\"assetId\": %d, \"amount\": 100, \"units\": 2.5}]}";

        send(400, post("/api/distribution/buys"), buys.formatted(depot, etf, 999999));
        assertThat(trades()).isZero();
        send(400, post("/api/distribution/buys"), buys.formatted(giro, etf, bond));
        assertThat(trades()).isZero();

        send(201, post("/api/distribution/buys"), buys.formatted(depot, etf, bond));
        String wealth = read("/api/wealth");
        // Paid from the cash of the depot
        assertThat(JsonPath.<Double>read(wealth, "$.depotList[0].cash")).isEqualTo(-500);
        assertThat(JsonPath.<Double>read(wealth, "$.depotList[0].cost")).isEqualTo(500);
    }
}
