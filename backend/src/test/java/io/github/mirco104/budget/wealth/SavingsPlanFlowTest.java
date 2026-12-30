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
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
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

    /** A Monday late in the month, so that the 1st is over and the 30th is not. */
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 28);
    private static LocalDate now = TODAY;

    @TestConfiguration
    static class MovableClock {
        @Bean
        @Primary
        Clock testClock() {
            return new Clock() {
                @Override
                public ZoneId getZone() {
                    return ZoneId.of("Europe/Berlin");
                }

                @Override
                public Clock withZone(ZoneId zone) {
                    return this;
                }

                @Override
                public Instant instant() {
                    return now.atTime(12, 0).atZone(getZone()).toInstant();
                }
            };
        }
    }

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private UserService userService;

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
        setToday(TODAY);
        // Runs are confirmed only with TRADES (R79)
        level("TRADES");
        giro = number(ok(post("/api/bank-accounts"), "{\"name\": \"Giro\"}"), "$.id");
        depot = number(ok(post("/api/bank-accounts"), "{\"name\": \"Depot A\", \"role\": \"DEPOT\"}"), "$.id");
        etf = asset("Welt-ETF");
        bond = asset("Anleihe-ETF");
    }

    private void level(String level) {
        jdbc.update("update users set wealth_level = ? where id = ?", level, user.getId());
    }

    private void setToday(LocalDate date) {
        now = date;
        today = date;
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
        return rate(name, amount, from, 1);
    }

    private String rate(String name, int amount, YearMonth from, int day) throws Exception {
        long goal = number(ok(post("/api/saving-goals"), "{\"name\": \"Ziel %s\", \"targetAmount\": 3000}".formatted(name)), "$.id");
        return JsonPath.read(ok(post("/api/planned-items"), """
                {"name": "%s", "amount": %d, "saving": true, "accountId": %d, "rhythmUnit": "MONTH", "rhythmCount": 1,
                 "anchorDate": "%s", "validFrom": "%s", "entryMode": "MANUAL", "workdaysOnly": true, "savingGoalId": %d}"""
                .formatted(name, amount, giro, from.atDay(day), from, goal)), "$.itemKey");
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

    // --- R75 ---

    /** What the user sees with Gesamtwert: value, paid in, performance and the history. */
    private List<String> numbers() throws Exception {
        return List.of(read("/api/wealth"), read("/api/wealth/history?period=MAX"), read("/api/wealth/history?period=M1"),
                read("/api/wealth/allocation?by=PLACE"), JsonPath.read(read("/api/depots/state"), "$.depots[0].total").toString());
    }

    @Test
    void confirmingTheTotalOfTodayChangesNoNumberTodayAndTomorrow() throws Exception {
        String trade = "{\"assetId\": %d, \"kind\": \"%s\", \"date\": \"%s\", \"units\": %s, \"price\": %s, \"depotAccountId\": %d, \"accountId\": %d}";
        String price = "{\"date\": \"%s\", \"price\": %s}";
        ok(post("/api/security-trades"), trade.formatted(etf, "BUY", today.minusDays(60), "10", "81.37", depot, giro));
        ok(post("/api/security-trades"), trade.formatted(etf, "SELL", today.minusDays(20), "3", "97.11", depot, depot));
        ok(post("/api/assets/" + etf + "/prices"), price.formatted(today.minusDays(2), "104.5"));
        level("TOTAL");
        List<String> before = numbers();

        ok(put("/api/depots/state/totals"), "{\"date\": \"%s\", \"depots\": [{\"accountId\": %d, \"total\": %s}]}"
                .formatted(today, depot, before.getLast()));

        assertThat(numbers()).isEqualTo(before);
        assertThat(JsonPath.<Boolean>read(read("/api/depots/state"), "$.due")).isFalse();

        setToday(today.plusDays(1));
        ok(post("/api/assets/" + etf + "/prices"), price.formatted(today, "111"));
        List<String> next = numbers();
        // 7 x 111 and the cash of the sale
        assertThat(new java.math.BigDecimal(next.getLast())).isEqualByComparingTo("1068.33");
        jdbc.update("delete from depot_values where account_id = ?", depot);
        assertThat(numbers()).isEqualTo(next);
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
    void withoutAPastTermASparrateBecomesASavingsPlanAndBackFromTheCurrentMonth() throws Exception {
        YearMonth month = YearMonth.from(today);
        String key = rate("Sparrate", 500, month.minusMonths(2), 30);

        String plans = send(201, post("/api/savings-plans"), plan("\"itemKey\": \"%s\",".formatted(key), "Sparplan ETF", 400,
                "MONTH", month.minusMonths(2).atDay(30), share(etf, 250) + "," + share(bond, 100)));

        assertThat(JsonPath.<String>read(plans, "$[0].name")).isEqualTo("Sparplan ETF");
        assertThat(JsonPath.<Double>read(plans, "$[0].open")).isEqualTo(50);
        assertThat(JsonPath.<String>read(plans, "$[0].depotName")).isEqualTo("Depot A");
        // The months before keep their plan; what the dialog does not show stays
        assertThat(item(month.minusMonths(1), key, "name")).isEqualTo("Sparrate");
        assertThat(item(month.minusMonths(1), key, "targetAccountId")).isEqualTo("null");
        // R87: invested it leaves its goal
        assertThat(item(month, key, "savingGoalName")).isEqualTo("null");
        assertThat(item(month, key, "entryMode")).isEqualTo("MANUAL");
        assertThat(item(month, key, "workdaysOnly")).isEqualTo("true");

        String changed = ok(put("/api/savings-plans/" + key), plan("", "Sparplan ETF", 300, "MONTH", month.minusMonths(2).atDay(30),
                share(bond, 300)));
        assertThat(JsonPath.<List<Double>>read(changed, "$[0].split[*].amount")).containsExactly(300.0);
        assertThat(JsonPath.<List<String>>read(changed, "$[*].itemKey")).containsExactly(key);

        assertThat(ok(delete("/api/savings-plans/" + key), "")).isEqualTo("[]");
        assertThat(item(month, key, "name")).isEqualTo("Sparplan ETF");
        assertThat(item(month, key, "targetAccountId")).isEqualTo("null");
        assertThat(JsonPath.<List<String>>read(read("/api/savings-plans/flow"), "$.accountList[*].name")).containsExactly("Sparplan ETF");
    }

    @Test
    void endingASplitKeepsTheMonthsBefore() throws Exception {
        YearMonth month = YearMonth.from(today);
        YearMonth last = month.minusMonths(1);
        String key = JsonPath.read(send(201, post("/api/savings-plans"), plan("\"validFrom\": \"%s\",".formatted(last), "Sparplan",
                100, "MONTH", last.atDay(30), share(etf, 100))), "$[0].itemKey");

        ok(delete("/api/savings-plans/" + key), "");

        String url = "/api/terms?from=%s&to=%s";
        assertThat(JsonPath.<Object>read(read(url.formatted(last.atDay(1), last.atEndOfMonth())), "$[0].run")).isEqualTo("OPEN");
        assertThat(JsonPath.<Object>read(read(url.formatted(month.atDay(1), month.atEndOfMonth())), "$[0].run")).isNull();
        // Saving it without a split ends the split as well, but it stays a savings plan
        ok(post("/api/savings-plans"), plan("\"itemKey\": \"%s\",".formatted(key), "Sparplan", 100, "MONTH", last.atDay(30), ""));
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

    // --- R80: from when a change counts ---

    private static final YearMonth DECEMBER = YearMonth.of(2026, 12);
    private static final YearMonth JANUARY = YearMonth.of(2027, 1);
    private static final LocalDate FIRST = LocalDate.of(2026, 12, 1);

    /** A savings plan from November on; its first term is the anchor. */
    private String planSince(String rhythm, LocalDate anchor, int amount) throws Exception {
        return JsonPath.read(send(201, post("/api/savings-plans"), plan("\"validFrom\": \"2026-11\",", "Sparplan", amount,
                rhythm, anchor, share(etf, amount))), "$[0].itemKey");
    }

    private void confirm(String key, LocalDate term) throws Exception {
        ok(post("/api/savings-plans/" + key + "/runs"), run(term, "DONE", buy(etf, "1")));
    }

    private List<String> runs(String from) throws Exception {
        List<java.util.Map<String, Object>> runs = JsonPath.read(read("/api/savings-plans"), "$[0].runs[?(@.date >= '%s')]".formatted(from));
        return runs.stream().map(r -> r.get("date") + " " + r.get("state")).toList();
    }

    private List<String> terms(YearMonth month) throws Exception {
        return JsonPath.read(read("/api/terms?from=%s&to=%s".formatted(month.atDay(1), month.atEndOfMonth())), "$[*].date");
    }

    private List<String> sharesFrom(String key) {
        return jdbc.queryForList("select amount from savings_plan_splits where item_key = ? order by id", java.math.BigDecimal.class,
                UUID.fromString(key)).stream().map(java.math.BigDecimal::toPlainString).toList();
    }

    private int versions(String key) {
        return jdbc.queryForObject("select count(*) from planned_items where item_key = ?", Integer.class, UUID.fromString(key));
    }

    @Test
    void anotherDayAfterTheTermOfTheMonthCountsFromTheNextMonth() throws Exception {
        String key = planSince("MONTH", LocalDate.of(2026, 11, 1), 250);
        confirm(key, FIRST);
        assertThat(JsonPath.<String>read(read("/api/savings-plans"), "$[0].changesFrom")).isEqualTo("2027-01");

        String changed = ok(put("/api/savings-plans/" + key), plan("", "Sparplan", 250, "MONTH", TODAY, share(etf, 250)));

        assertThat(runs("2026-12-01")).containsExactly("2026-12-01 DONE");
        assertThat(terms(DECEMBER)).containsExactly("2026-12-01");
        assertThat(terms(JANUARY)).containsExactly("2027-01-28");
        assertThat(JsonPath.<String>read(changed, "$[0].anchorDate")).isEqualTo("2026-11-01");
        assertThat(JsonPath.<String>read(changed, "$[0].next.from")).isEqualTo("2027-01");
        assertThat(JsonPath.<String>read(changed, "$[0].next.anchorDate")).isEqualTo("2026-12-28");
        assertThat(JsonPath.<String>read(changed, "$[0].nextDate")).isEqualTo("2027-01-28");
        assertThat(JsonPath.<Object>read(changed, "$[0].until")).isNull();
    }

    @Test
    void theAutomaticEntryBooksTheMonthOnlyOnce() throws Exception {
        String key = planSince("MONTH", LocalDate.of(2026, 11, 1), 250);
        jdbc.update("update planned_items set entry_mode = 'AUTO' where item_key = ?", UUID.fromString(key));
        String saving = "select count(*) from transactions where account_id = ?";
        read("/api/terms?from=2026-12-01&to=2026-12-31");
        read("/api/dashboard?month=2026-12");
        int before = jdbc.queryForObject(saving, Integer.class, depot);
        assertThat(before).isEqualTo(2);

        ok(put("/api/savings-plans/" + key), plan("", "Sparplan", 250, "MONTH", TODAY, share(etf, 250)));
        read("/api/terms?from=2026-12-01&to=2026-12-31");
        read("/api/dashboard?month=2026-12");

        assertThat(terms(DECEMBER)).containsExactly("2026-12-01");
        assertThat(jdbc.queryForObject(saving, Integer.class, depot)).isEqualTo(before);
    }

    @Test
    void anotherWeekdayKeepsTheRunsOfTheMonth() throws Exception {
        String key = planSince("WEEK", LocalDate.of(2026, 11, 2), 25);
        confirm(key, LocalDate.of(2026, 12, 7));

        ok(put("/api/savings-plans/" + key), plan("", "Sparplan", 25, "WEEK", LocalDate.of(2026, 12, 30), share(etf, 25)));

        assertThat(runs("2026-12-01"))
                .containsExactly("2026-12-28 OPEN", "2026-12-21 OPEN", "2026-12-14 OPEN", "2026-12-07 DONE");
        assertThat(terms(DECEMBER)).hasSize(4);
        assertThat(terms(JANUARY)).containsExactly("2027-01-06", "2027-01-13", "2027-01-20", "2027-01-27");
    }

    @Test
    void beforeTheTermOfTheMonthAChangeCountsAtOnce() throws Exception {
        String key = planSince("MONTH", LocalDate.of(2026, 11, 30), 250);
        String before = read("/api/savings-plans");
        assertThat(JsonPath.<Object>read(before, "$[0].changesFrom")).isNull();

        String changed = ok(put("/api/savings-plans/" + key), plan("", "Sparplan", 300, "MONTH", TODAY.plusDays(1), share(etf, 300)));

        assertThat(terms(DECEMBER)).containsExactly("2026-12-29");
        assertThat(JsonPath.<Double>read(changed, "$[0].rate")).isEqualTo(300);
        assertThat(JsonPath.<Object>read(changed, "$[0].next")).isNull();
        assertThat(terms(YearMonth.of(2026, 11))).containsExactly("2026-11-30");
    }

    @Test
    void amountDepotAndAccountWaitForTheNextMonthAndSavingAgainReplacesThat() throws Exception {
        String key = planSince("MONTH", LocalDate.of(2026, 11, 1), 250);
        long second = number(ok(post("/api/bank-accounts"), "{\"name\": \"Depot B\", \"role\": \"DEPOT\"}"), "$.id");
        long savings = number(ok(post("/api/bank-accounts"), "{\"name\": \"Tagesgeld\"}"), "$.id");
        LocalDate anchor = LocalDate.of(2026, 11, 1);

        ok(put("/api/savings-plans/" + key), plan("", "Sparplan", 400, "MONTH", anchor, share(etf, 400)));
        String moved = ok(put("/api/savings-plans/" + key), plan("", "Sparplan", 400, "MONTH", anchor, share(etf, 300) + "," + share(bond, 100))
                .replace("\"depotAccountId\": " + depot, "\"depotAccountId\": " + second)
                .replace("\"accountId\": " + giro, "\"accountId\": " + savings));

        assertThat(versions(key)).isEqualTo(2);
        assertThat(JsonPath.<Double>read(moved, "$[0].rate")).isEqualTo(250);
        assertThat(JsonPath.<String>read(moved, "$[0].depotName")).isEqualTo("Depot A");
        assertThat(JsonPath.<String>read(moved, "$[0].accountName")).isEqualTo("Giro");
        assertThat(JsonPath.<List<Double>>read(moved, "$[0].split[*].amount")).containsExactly(250.0);
        assertThat(JsonPath.<Double>read(moved, "$[0].next.rate")).isEqualTo(400);
        assertThat(JsonPath.<String>read(moved, "$[0].next.depotName")).isEqualTo("Depot B");
        assertThat(JsonPath.<String>read(moved, "$[0].next.accountName")).isEqualTo("Tagesgeld");
        assertThat(JsonPath.<List<Double>>read(moved, "$[0].next.split[*].amount")).containsExactly(300.0, 100.0);

        // R79: the purchase of the term goes to the depot of the term, also when it is confirmed in January
        setToday(LocalDate.of(2027, 1, 2));
        confirm(key, FIRST);
        assertThat(jdbc.queryForObject("select depot_account_id from security_trades where owner_id = ?", Long.class, user.getId()))
                .isEqualTo(depot);

        // Back to what it was: nothing is left to wait for
        setToday(TODAY);
        String back = ok(put("/api/savings-plans/" + key), plan("", "Sparplan", 250, "MONTH", anchor, share(etf, 250)));
        assertThat(versions(key)).isEqualTo(2);
        assertThat(JsonPath.<Object>read(back, "$[0].next")).isNull();
    }

    @Test
    void anotherSplitCountsAtOnceForTheOpenRunsOfTheMonth() throws Exception {
        String key = planSince("MONTH", LocalDate.of(2026, 11, 1), 250);

        String changed = ok(put("/api/savings-plans/" + key), plan("", "Sparplan", 250, "MONTH", LocalDate.of(2026, 11, 1), share(bond, 250)));

        assertThat(JsonPath.<List<String>>read(changed, "$[0].runs[0].shares[*].assetName")).containsExactly("Anleihe-ETF");
        assertThat(JsonPath.<List<String>>read(changed, "$[0].runs[1].shares[*].assetName")).containsExactly("Welt-ETF");
    }

    /** R80: once a state waits for January, saving changes only that one. */
    @Test
    void savingAgainNeverChangesTheMonthBeforeAComingState() throws Exception {
        String key = JsonPath.read(send(201, post("/api/savings-plans"), plan("\"validFrom\": \"2026-11\",", "Sparplan", 250,
                "MONTH", LocalDate.of(2026, 11, 1), share(etf, 100) + "," + share(bond, 150))), "$[0].itemKey");
        long second = number(ok(post("/api/bank-accounts"), "{\"name\": \"Depot B\", \"role\": \"DEPOT\"}"), "$.id");
        String moved = plan("", "Sparplan", 250, "MONTH", LocalDate.of(2026, 11, 1), share(etf, 50) + "," + share(bond, 200))
                .replace("\"depotAccountId\": " + depot, "\"depotAccountId\": " + second);
        String onlySplit = moved.replace("\"amount\": 50", "\"amount\": 90").replace("\"amount\": 200", "\"amount\": 160");

        for (String body : List.of(moved, moved, onlySplit, onlySplit)) {
            String plans = ok(put("/api/savings-plans/" + key), body);
            assertThat(JsonPath.<List<Double>>read(plans, "$[0].split[*].amount")).containsExactlyInAnyOrder(100.0, 150.0);
            assertThat(JsonPath.<List<Double>>read(plans, "$[0].runs[0].shares[*].amount")).containsExactlyInAnyOrder(100.0, 150.0);
            assertThat(JsonPath.<String>read(plans, "$[0].depotName")).isEqualTo("Depot A");
            assertThat(JsonPath.<String>read(plans, "$[0].next.depotName")).isEqualTo("Depot B");
        }
        assertThat(JsonPath.<List<Double>>read(read("/api/savings-plans"), "$[0].next.split[*].amount"))
                .containsExactlyInAnyOrder(90.0, 160.0);
        assertThat(versions(key)).isEqualTo(2);
    }

    /** The coming state can also come from the plan, before the term of the month. */
    @Test
    void aComingStateFromThePlanIsTheOneThatIsChanged() throws Exception {
        String key = planSince("MONTH", LocalDate.of(2026, 11, 30), 250);
        ok(put("/api/planned-items/" + itemId(key)), """
                {"name": "Sparplan", "amount": 300, "saving": true, "accountId": %d, "rhythmUnit": "MONTH", "rhythmCount": 1,
                 "anchorDate": "2026-11-30", "validFrom": "2027-01", "entryMode": "MANUAL", "targetAccountId": %d}"""
                .formatted(giro, depot));
        assertThat(JsonPath.<String>read(read("/api/savings-plans"), "$[0].changesFrom")).isEqualTo("2027-01");

        String plans = ok(put("/api/savings-plans/" + key), plan("", "Sparplan", 300, "MONTH", LocalDate.of(2026, 11, 30), share(bond, 300)));

        assertThat(JsonPath.<Double>read(plans, "$[0].rate")).isEqualTo(250);
        assertThat(JsonPath.<List<String>>read(plans, "$[0].split[*].assetName")).containsExactly("Welt-ETF");
        assertThat(JsonPath.<List<String>>read(plans, "$[0].next.split[*].assetName")).containsExactly("Anleihe-ETF");
    }

    /** A Sparrate only raised in the plan keeps that when it is invested. */
    @Test
    void investingKeepsAnAmountPlannedForTheNextMonth() throws Exception {
        String key = rate("Sparrate", 500, YearMonth.of(2026, 11));
        ok(put("/api/planned-items/" + itemId(key)), """
                {"name": "Sparrate", "amount": 600, "saving": true, "accountId": %d, "rhythmUnit": "MONTH", "rhythmCount": 1,
                 "anchorDate": "2026-11-01", "validFrom": "2027-01", "entryMode": "MANUAL"}""".formatted(giro));

        send(201, post("/api/savings-plans"), plan("\"itemKey\": \"%s\",".formatted(key), "Sparrate", 500, "MONTH",
                LocalDate.of(2026, 11, 1), share(etf, 500)));

        assertThat(item(DECEMBER.plusMonths(1), key, "amount")).isEqualTo("-600.0");
        assertThat(item(DECEMBER.plusMonths(1), key, "targetAccountId")).isEqualTo(String.valueOf(depot));
        assertThat(versions(key)).isEqualTo(2);
    }

    private int itemId(String key) {
        return jdbc.queryForObject("select id from planned_items where item_key = ? order by valid_from limit 1", Integer.class,
                UUID.fromString(key));
    }

    /** R80: a term ahead that is ticked off, skipped or paid early keeps its month. */
    @ParameterizedTest
    @CsvSource({"MONTH, 2026-11-30, 2026-12-28, TICK", "MONTH, 2026-11-30, 2026-12-28, SKIP", "MONTH, 2026-11-30, 2026-12-28, EARLY",
            "WEEK, 2026-12-30, 2026-12-29, TICK", "WEEK, 2026-12-30, 2026-12-29, SKIP", "WEEK, 2026-12-30, 2026-12-29, EARLY"})
    void aTermAnsweredBeforeItsDayKeepsItsMonth(String rhythm, LocalDate anchor, LocalDate other, String how) throws Exception {
        String key = planSince(rhythm, anchor, 250);
        LocalDate term = LocalDate.of(2026, 12, 30);
        jdbc.update("update planned_items set entry_mode = 'AUTO' where item_key = ?", UUID.fromString(key));
        String at = "{\"itemId\": %d, \"date\": \"%s\"}".formatted(itemId(key), term);
        switch (how) {
            case "TICK" -> ok(post("/api/terms/paid"), at);
            case "SKIP" -> ok(post("/api/terms/skip"), at);
            default -> ok(post("/api/terms/paid"), at.replace("}", ", \"bookingDate\": \"2026-12-28\"}"));
        }
        String count = "select count(*) from transactions where account_id = ? and booking_date >= date '2026-12-01'";
        int before = jdbc.queryForObject(count, Integer.class, depot);

        String plans = ok(put("/api/savings-plans/" + key), plan("", "Sparplan", 250, rhythm, other, share(etf, 250)));

        assertThat(JsonPath.<String>read(plans, "$[0].next.from")).isEqualTo("2027-01");
        assertThat(terms(DECEMBER)).containsExactly("2026-12-30");
        setToday(LocalDate.of(2026, 12, 31));
        read("/api/dashboard?month=2026-12");
        read("/api/terms?from=2026-12-01&to=2026-12-31");
        assertThat(jdbc.queryForObject(count, Integer.class, depot)).isEqualTo(before);
    }

    @Test
    void investingAfterTheTermOfTheMonthStartsInTheNextOne() throws Exception {
        String key = rate("Sparrate", 500, YearMonth.of(2026, 11));
        String itemKey = "\"itemKey\": \"%s\",".formatted(key);

        String plans = send(201, post("/api/savings-plans"), plan(itemKey, "Sparrate", 500, "MONTH", LocalDate.of(2026, 11, 1), share(etf, 500)));

        // Decision 187: shown at once with the month it starts in
        assertThat(JsonPath.<List<String>>read(plans, "$[*].startsFrom")).containsExactly("2027-01");
        assertThat(JsonPath.<String>read(read("/api/saving-goals"), "$[0].rate.investedFrom")).isEqualTo("2027-01");
        assertThat(item(DECEMBER.plusMonths(1), key, "targetAccountId")).isEqualTo(String.valueOf(depot));
        assertThat(sharesFrom(key)).containsExactly("500.00");
        assertThat(item(DECEMBER, key, "targetAccountId")).isEqualTo("null");

        // Changing it before it starts replaces the future version, and it can be taken back
        ok(post("/api/savings-plans"), plan(itemKey, "Sparrate", 500, "MONTH", LocalDate.of(2026, 11, 1), share(bond, 400)));
        assertThat(versions(key)).isEqualTo(2);
        assertThat(sharesFrom(key)).containsExactly("400.00");
        ok(delete("/api/savings-plans/" + key), "");
        assertThat(JsonPath.<Object>read(read("/api/saving-goals"), "$[0].rate.investedFrom")).isNull();
        assertThat(sharesFrom(key)).isEmpty();

        ok(post("/api/savings-plans"), plan(itemKey, "Sparrate", 500, "MONTH", LocalDate.of(2026, 11, 1), share(etf, 500)));
        setToday(LocalDate.of(2027, 1, 2));
        assertThat(runs("2026-11-01")).containsExactly("2027-01-01 OPEN");
    }

    @Test
    void onlySettingAsideAfterTheTermOfTheMonthEndsThePlanWithIt() throws Exception {
        String key = planSince("MONTH", LocalDate.of(2026, 11, 1), 250);

        String plans = ok(delete("/api/savings-plans/" + key), "");

        assertThat(JsonPath.<String>read(plans, "$[0].until")).isEqualTo("2026-12");
        assertThat(JsonPath.<Object>read(plans, "$[0].nextDate")).isNull();
        assertThat(JsonPath.<Object>read(plans, "$[0].next")).isNull();
        assertThat(JsonPath.<List<Double>>read(plans, "$[0].split[*].amount")).containsExactly(250.0);
        assertThat(runs("2026-12-01")).containsExactly("2026-12-01 OPEN");
        assertThat(item(JANUARY, key, "targetAccountId")).isEqualTo("null");
        // Twice changes nothing more, and saving it goes on with it
        ok(delete("/api/savings-plans/" + key), "");
        assertThat(versions(key)).isEqualTo(2);
        String again = ok(put("/api/savings-plans/" + key), plan("", "Sparplan", 250, "MONTH", LocalDate.of(2026, 11, 1), share(etf, 250)));
        assertThat(JsonPath.<Object>read(again, "$[0].until")).isNull();
        assertThat(JsonPath.<Object>read(again, "$[0].next")).isNull();
        assertThat(versions(key)).isEqualTo(2);

        ok(delete("/api/savings-plans/" + key), "");
        setToday(LocalDate.of(2027, 1, 2));
        assertThat(read("/api/savings-plans")).isEqualTo("[]");
    }

    @Test
    void anAnswerForTheMonthStaysWithItsTermAfterAChange() throws Exception {
        String key = planSince("MONTH", LocalDate.of(2026, 11, 1), 250);
        jdbc.update("insert into savings_plan_runs (owner_id, item_key, run_month, state) values (?, ?, ?, 'DONE')",
                user.getId(), UUID.fromString(key), FIRST);

        ok(put("/api/savings-plans/" + key), plan("", "Sparplan", 250, "MONTH", TODAY, share(etf, 250)));

        assertThat(runs("2026-12-01")).containsExactly("2026-12-01 DONE");
    }

    @Test
    void aLaterAmountFromThePlanStaysWhenTheDepotChanges() throws Exception {
        String key = rate("Sparrate", 500, YearMonth.of(2026, 11), 30);
        int id = ((Number) JsonPath.<List<Object>>read(read("/api/plan?month=2026-12"), "$.items[*].id").getFirst()).intValue();
        ok(put("/api/planned-items/" + id), """
                {"name": "Sparrate", "amount": 600, "saving": true, "accountId": %d, "rhythmUnit": "MONTH", "rhythmCount": 1,
                 "anchorDate": "2026-11-30", "validFrom": "2027-03", "entryMode": "MANUAL"}""".formatted(giro));

        send(201, post("/api/savings-plans"), plan("\"itemKey\": \"%s\",".formatted(key), "Sparrate", 500, "MONTH",
                LocalDate.of(2026, 11, 30), share(etf, 500)));

        assertThat(item(YearMonth.of(2027, 3), key, "targetAccountId")).isEqualTo(String.valueOf(depot));
        assertThat(item(YearMonth.of(2027, 3), key, "amount")).contains("600");
    }

    @Test
    void anAmountTypedWhenInvestingWinsOverThePlannedOneOfTheNextMonth() throws Exception {
        for (int typed : List.of(300, 250)) {
            String key = rate("Rate " + typed, 250, YearMonth.of(2026, 11));
            int id = jdbc.queryForObject("select id from planned_items where item_key = ?", Integer.class, UUID.fromString(key));
            for (String planned : List.of("400;2027-01", "450;2027-03")) {
                String[] change = planned.split(";");
                ok(put("/api/planned-items/" + id), """
                        {"name": "Rate %d", "amount": %s, "saving": true, "accountId": %d, "rhythmUnit": "MONTH", "rhythmCount": 1,
                         "anchorDate": "2026-11-01", "validFrom": "%s", "entryMode": "MANUAL"}"""
                        .formatted(typed, change[0], giro, change[1]));
                id = jdbc.queryForObject("select max(id) from planned_items where item_key = ?", Integer.class, UUID.fromString(key));
            }

            send(201, post("/api/savings-plans"), plan("\"itemKey\": \"%s\",".formatted(key), "Rate " + typed, typed, "MONTH",
                    LocalDate.of(2026, 11, 1), share(etf, typed)));

            assertThat(item(DECEMBER, key, "amount")).contains("250");
            // Only an amount that was not changed in the dialog leaves the planned one
            assertThat(item(JANUARY, key, "amount")).contains(typed == 300 ? "300" : "400");
            assertThat(item(YearMonth.of(2027, 3), key, "amount")).contains("450");
            assertThat(item(JANUARY, key, "targetAccountId")).isEqualTo(String.valueOf(depot));
            assertThat(item(YearMonth.of(2027, 3), key, "targetAccountId")).isEqualTo(String.valueOf(depot));
        }
    }

    @Test
    void aPlanThatStartsLaterShowsAndKeepsItsSplit() throws Exception {
        String created = send(201, post("/api/savings-plans"), plan("\"validFrom\": \"2027-02\",", "Später", 100, "MONTH",
                LocalDate.of(2027, 2, 1), share(etf, 100)));
        String key = JsonPath.read(created, "$[0].itemKey");
        assertThat(JsonPath.<List<Double>>read(created, "$[0].split[*].amount")).containsExactly(100.0);
        assertThat(JsonPath.<Double>read(created, "$[0].open")).isEqualTo(0);
        assertThat(JsonPath.<Object>read(created, "$[0].until")).isNull();

        String changed = ok(put("/api/savings-plans/" + key), plan("", "Noch später", 120, "MONTH", LocalDate.of(2027, 2, 1), share(etf, 120)));

        assertThat(JsonPath.<List<Double>>read(changed, "$[0].split[*].amount")).containsExactly(120.0);
        assertThat(versions(key)).isEqualTo(1);
        assertThat(terms(JANUARY)).isEmpty();
    }

    // --- P14 together with a savings plan ---

    /** P14, decision 132: money in the depot that is not bought with yet keeps its month, also from the item dialog. */
    @Test
    void aTransferredTermKeepsItsMonthWhenTheItemGetsAnotherDay() throws Exception {
        String key = planSince("MONTH", LocalDate.of(2026, 11, 1), 250);
        int id = itemId(key);
        ok(post("/api/terms/paid"), "{\"itemId\": %d, \"date\": \"2026-12-01\"}".formatted(id));
        assertThat(JsonPath.<String>read(read("/api/terms?from=2026-12-01&to=2026-12-31"), "$[0].status")).isEqualTo("TRANSFERRED");
        String change = """
                {"name": "Sparplan", "amount": 250, "saving": true, "accountId": %d, "rhythmUnit": "MONTH", "rhythmCount": 1,
                 "anchorDate": "2026-12-28", "validFrom": "2026-12", "entryMode": "AUTO", "targetAccountId": %d}""".formatted(giro, depot);

        String preview = ok(post("/api/planned-items/past-terms?itemId=" + id), change);
        assertThat(JsonPath.<String>read(preview, "$.validFrom")).isEqualTo("2027-01");
        ok(put("/api/planned-items/" + id), change);

        assertThat(terms(DECEMBER)).containsExactly("2026-12-01");
        assertThat(terms(JANUARY)).containsExactly("2027-01-28");
    }

    /** P14: when a term of the next month is done already, the split waits with the change of the savings plan. */
    @Test
    void theSplitWaitsWithAChangeThatIsHeldBackByATermDoneAheadOfTime() throws Exception {
        String key = planSince("MONTH", LocalDate.of(2026, 11, 1), 250);
        ok(post("/api/terms/paid"), "{\"itemId\": %d, \"date\": \"2027-01-01\", \"bookingDate\": \"2026-12-28\"}"
                .formatted(itemId(key)));

        ok(put("/api/savings-plans/" + key), plan("", "Sparplan", 300, "MONTH", TODAY, share(bond, 300)));

        assertThat(terms(JANUARY)).containsExactly("2027-01-01");
        assertThat(terms(YearMonth.of(2027, 2))).containsExactly("2027-02-28");
        assertThat(jdbc.queryForList("select valid_from from savings_plan_splits where item_key = ? order by valid_from",
                java.sql.Date.class, UUID.fromString(key)).stream().map(d -> d.toLocalDate().toString()).toList())
                .containsExactly("2026-11-01", "2027-02-01");
    }

    private String payJanuaryAhead(String key) throws Exception {
        return ok(post("/api/terms/paid"), "{\"itemId\": %d, \"date\": \"2027-01-01\", \"bookingDate\": \"2026-12-28\"}"
                .formatted(itemId(key)));
    }

    /** R80: the month is said before saving, and the waiting state is shown and changed, not lost. */
    @Test
    void aTermPaidAheadHoldsBackEveryChangeAndTheWaitingStateIsShown() throws Exception {
        String key = planSince("MONTH", LocalDate.of(2026, 11, 1), 250);
        payJanuaryAhead(key);
        assertThat(JsonPath.<String>read(read("/api/savings-plans"), "$[0].changesFrom")).isEqualTo("2027-02");

        String changed = ok(put("/api/savings-plans/" + key), plan("", "Sparplan", 300, "MONTH", TODAY, share(bond, 300)));
        assertThat(JsonPath.<String>read(changed, "$[0].next.from")).isEqualTo("2027-02");
        assertThat(JsonPath.<Double>read(changed, "$[0].next.rate")).isEqualTo(300);
        assertThat(JsonPath.<Integer>read(changed, "$[0].next.split[0].assetId")).isEqualTo((int) bond);
        assertThat(JsonPath.<Object>read(changed, "$[0].until")).isNull();

        // "Ändern" sends the waiting state back with another name and day
        String again = ok(put("/api/savings-plans/" + key),
                plan("", "Neu", 300, "MONTH", LocalDate.of(2026, 12, 15), share(bond, 300)));
        assertThat(JsonPath.<String>read(again, "$[0].next.from")).isEqualTo("2027-02");
        assertThat(JsonPath.<String>read(again, "$[0].next.name")).isEqualTo("Neu");
        assertThat(JsonPath.<Integer>read(again, "$[0].next.split[0].assetId")).isEqualTo((int) bond);
        assertThat(terms(JANUARY)).containsExactly("2027-01-01");
        assertThat(terms(YearMonth.of(2027, 2))).containsExactly("2027-02-15");
        assertThat(versions(key)).isEqualTo(2);
    }

    /** R80: the term paid ahead counts too when the current month has none that is over or answered. */
    @Test
    void aTermPaidAheadHoldsBackAChangeAlsoWhenTheCurrentMonthIsOpen() throws Exception {
        String key = planSince("MONTH", LocalDate.of(2026, 11, 30), 250);
        ok(post("/api/terms/paid"), "{\"itemId\": %d, \"date\": \"2027-01-30\", \"bookingDate\": \"2026-12-28\"}"
                .formatted(itemId(key)));

        assertThat(JsonPath.<String>read(read("/api/savings-plans"), "$[0].changesFrom")).isEqualTo("2027-02");
    }

    /** "Nur zur Seite legen" after a term paid ahead: the plan shows its last month. */
    @Test
    void onlySettingAsideWaitsForTheTermPaidAhead() throws Exception {
        String key = planSince("MONTH", LocalDate.of(2026, 11, 1), 250);
        payJanuaryAhead(key);

        String plans = ok(delete("/api/savings-plans/" + key), "");

        assertThat(JsonPath.<String>read(plans, "$[0].until")).isEqualTo("2027-01");
        assertThat(JsonPath.<Object>read(plans, "$[0].next")).isNull();
    }

    /** A version of the next month that differs only in the way it is entered: item and split start together. */
    @Test
    void itemAndSplitStartTogetherWhenALaterVersionExists() throws Exception {
        String key = planSince("MONTH", LocalDate.of(2026, 11, 1), 250);
        ok(put("/api/planned-items/" + itemId(key)), """
                {"name": "Sparplan", "amount": 250, "saving": true, "accountId": %d, "rhythmUnit": "MONTH", "rhythmCount": 1,
                 "anchorDate": "2026-11-01", "validFrom": "2027-01", "entryMode": "MANUAL", "targetAccountId": %d}""".formatted(giro, depot));
        int january = jdbc.queryForObject("select id from planned_items where item_key = ? order by valid_from desc limit 1",
                Integer.class, UUID.fromString(key));
        ok(post("/api/terms/paid"), "{\"itemId\": %d, \"date\": \"2027-01-01\", \"bookingDate\": \"2026-12-28\"}".formatted(january));

        String changed = ok(put("/api/savings-plans/" + key),
                plan("", "Sparplan", 300, "MONTH", TODAY, share(etf, 200) + "," + share(bond, 100)));

        assertThat(item(JANUARY, key, "amount")).startsWith("-250");
        assertThat(item(YearMonth.of(2027, 2), key, "amount")).startsWith("-300");
        assertThat(jdbc.queryForList("select distinct valid_from from savings_plan_splits where item_key = ? order by valid_from",
                java.sql.Date.class, UUID.fromString(key)).stream().map(d -> d.toLocalDate().toString()).toList())
                .containsExactly("2026-11-01", "2027-02-01");
        assertThat(JsonPath.<String>read(changed, "$[0].next.from")).isEqualTo("2027-02");
    }

    // --- R79: the booking of the term decides ---

    @Test
    void aTermBookedBeforeInvestingIsNotInTheDepot() throws Exception {
        String key = rate("Sparrate", 500, YearMonth.of(2026, 11), 30);
        int id = ((Number) JsonPath.<List<Object>>read(read("/api/plan?month=2026-12"), "$.items[*].id").getFirst()).intValue();
        // Ticked off without a depot, then invested from the same version on (the split is older than the depot)
        ok(post("/api/terms/paid"), "{\"itemId\": %d, \"date\": \"2026-11-30\"}".formatted(id));
        ok(put("/api/planned-items/" + id), """
                {"name": "Sparrate", "amount": 500, "saving": true, "accountId": %d, "rhythmUnit": "MONTH", "rhythmCount": 1,
                 "anchorDate": "2026-11-30", "validFrom": "2026-11", "entryMode": "MANUAL", "targetAccountId": %d}""".formatted(giro, depot));
        jdbc.update("insert into savings_plan_splits (owner_id, item_key, valid_from, asset_id, amount) values (?, ?, ?, ?, 500)",
                user.getId(), UUID.fromString(key), LocalDate.of(2026, 11, 1), etf);

        String plans = read("/api/savings-plans");

        assertThat(JsonPath.<Double>read(plans, "$[0].runs[0].transferred")).isEqualTo(500);
        assertThat(JsonPath.<Boolean>read(plans, "$[0].runs[0].inDepot")).isFalse();
    }

    // --- R79: who is asked ---

    @Test
    void belowTradesTheTransferFulfilsTheTermAndNothingIsAsked() throws Exception {
        String key = planSince("MONTH", LocalDate.of(2026, 11, 1), 250);
        confirm(key, LocalDate.of(2026, 11, 1));
        int id = jdbc.queryForObject("select id from planned_items where item_key = ?", Integer.class, UUID.fromString(key));
        ok(post("/api/terms/paid"), "{\"itemId\": %d, \"date\": \"2026-12-01\"}".formatted(id));
        String december = "/api/terms?from=2026-12-01&to=2026-12-31";
        assertThat(JsonPath.<String>read(read(december), "$[0].status")).isEqualTo("TRANSFERRED");

        for (String level : List.of("HOLDINGS", "TOTAL")) {
            level(level);
            // What was confirmed stays, and the transfer of December is shown
            assertThat(runs("2026-11-01")).containsExactly("2026-12-01 OPEN", "2026-11-01 DONE");
            assertThat(JsonPath.<Double>read(read("/api/savings-plans"), "$[0].runs[0].transferred")).isEqualTo(250);
            assertThat(JsonPath.<String>read(read(december), "$[0].status")).isEqualTo("FULFILLED");
            send(409, post("/api/savings-plans/" + key + "/runs"), run(FIRST, "DONE", buy(etf, "1")));
        }

        level("TRADES");
        assertThat(runs("2026-11-01")).containsExactly("2026-12-01 OPEN", "2026-11-01 DONE");
    }

    /** R83: the last terms stay on the card, also of a savings plan without a split. */
    @Test
    void belowTradesTheLastTermsAreShownAndASkippedOneCanBeUndone() throws Exception {
        level("TOTAL");
        String key = JsonPath.read(send(201, post("/api/savings-plans"), plan("\"validFrom\": \"2026-10\",", "Sparplan", 250,
                "MONTH", LocalDate.of(2026, 10, 1), "")), "$[0].itemKey");
        int id = jdbc.queryForObject("select id from planned_items where item_key = ?", Integer.class, UUID.fromString(key));
        ok(post("/api/terms/paid"), "{\"itemId\": %d, \"date\": \"2026-11-01\"}".formatted(id));
        ok(post("/api/terms/skip"), "{\"itemId\": %d, \"date\": \"2026-12-01\"}".formatted(id));

        for (String level : List.of("HOLDINGS", "TOTAL")) {
            level(level);
            // October is neither booked nor skipped, nobody is asked for it
            assertThat(runs("2026-10-01")).containsExactly("2026-12-01 SKIPPED", "2026-11-01 OPEN");
        }

        ok(delete("/api/savings-plans/" + key + "/runs/2026-12-01"), "");
        assertThat(runs("2026-10-01")).containsExactly("2026-11-01 OPEN");
        level("TRADES");
        assertThat(runs("2026-10-01")).isEmpty();
    }

    @Test
    void aTermWhosePurchaseIsInAHoldingIsNotAsked() throws Exception {
        String key = JsonPath.read(send(201, post("/api/savings-plans"), plan("\"validFrom\": \"2026-11\",", "Sparplan", 250,
                "MONTH", LocalDate.of(2026, 11, 1), share(etf, 200) + "," + share(bond, 50))), "$[0].itemKey");
        long other = number(ok(post("/api/bank-accounts"), "{\"name\": \"Depot B\", \"role\": \"DEPOT\"}"), "$.id");
        holding(etf, depot, FIRST);
        // One asset is missing, and another depot does not count
        holding(bond, other, FIRST);
        assertThat(runs("2026-11-01")).containsExactly("2026-12-01 OPEN", "2026-11-01 OPEN");

        holding(bond, depot, LocalDate.of(2026, 11, 15));

        assertThat(runs("2026-11-01")).containsExactly("2026-12-01 OPEN");
        String november = read("/api/terms?from=2026-11-01&to=2026-11-30");
        assertThat(JsonPath.<Object>read(november, "$[0].run")).isNull();
        send(409, post("/api/savings-plans/" + key + "/runs"), run(LocalDate.of(2026, 11, 1), "SKIPPED", ""));

        holding(bond, depot, FIRST);
        assertThat(runs("2026-11-01")).isEmpty();
    }

    private void holding(long asset, long account, LocalDate date) throws Exception {
        ok(post("/api/security-trades"), """
                {"assetId": %d, "kind": "HOLDING", "date": "%s", "units": 2, "price": 100, "depotAccountId": %d}"""
                .formatted(asset, date, account));
    }

    // --- R81 ---

    @Test
    void savedWithoutASplitTheStoredOneStays() throws Exception {
        String created = ok(post("/api/savings-plans"), plan("", "Sparplan", 60, "MONTH", today.plusDays(1),
                share(etf, 40) + "," + share(bond, 20)));
        String key = JsonPath.read(created, "$[0].itemKey");
        level("TOTAL");
        String noShares = "\"shares\": null";

        String lower = ok(put("/api/savings-plans/" + key),
                plan("", "Sparplan", 30, "MONTH", today.plusDays(1), "").replace("\"shares\": []", noShares));
        assertThat(JsonPath.<List<Double>>read(lower, "$[0].split[*].amount")).containsExactlyInAnyOrder(20.0, 10.0);

        String higher = ok(put("/api/savings-plans/" + key),
                plan("", "Sparplan", 100, "MONTH", today.plusDays(1), "").replace("\"shares\": []", noShares));
        assertThat(JsonPath.<List<Double>>read(higher, "$[0].split[*].amount")).containsExactlyInAnyOrder(40.0, 20.0);
        assertThat(JsonPath.<Double>read(higher, "$[0].open")).isEqualTo(40);

        // A new one starts without a split
        String fresh = ok(post("/api/savings-plans"),
                plan("", "Neu", 50, "MONTH", today.plusDays(1), "").replace("\"shares\": []", noShares));
        assertThat(JsonPath.<List<Double>>read(fresh, "$[?(@.name == 'Neu')].open")).containsExactly(50.0);
    }

    @Test
    void aRateLoweredInThePlanCutsTheSplitInTheFlowAndInTheRun() throws Exception {
        String key = JsonPath.read(send(201, post("/api/savings-plans"), plan("\"validFrom\": \"2026-12\",", "Sparplan", 60,
                "MONTH", FIRST, share(etf, 40) + "," + share(bond, 20))), "$[0].itemKey");
        jdbc.update("update planned_items set amount = -30 where item_key = ?", UUID.fromString(key));

        String plans = read("/api/savings-plans");

        assertThat(JsonPath.<List<Double>>read(plans, "$[0].split[*].amount")).containsExactlyInAnyOrder(20.0, 10.0);
        assertThat(JsonPath.<List<Double>>read(plans, "$[0].runs[0].shares[*].amount")).containsExactlyInAnyOrder(20.0, 10.0);
        assertThat(JsonPath.<Double>read(plans, "$[0].runs[0].shortfall")).isEqualTo(30);
        assertThat(JsonPath.<List<Double>>read(read("/api/savings-plans/flow"), "$.planList[0].parts[*].monthly"))
                .containsExactlyInAnyOrder(20.0, 10.0);
        ok(post("/api/savings-plans/" + key + "/runs"), run(FIRST, "DONE", buy(etf, "2") + "," + buy(bond, "1")));
        assertThat(jdbc.queryForObject("select sum(amount) from security_trades where owner_id = ?", Double.class, user.getId()))
                .isEqualTo(30.0);
    }

    @Test
    void aTinyPriceKeepsThePaidAmount() throws Exception {
        send(204, post("/api/distribution/buys"),
                "{\"depotAccountId\": %d, \"buys\": [{\"assetId\": %d, \"amount\": 100, \"units\": 12048192.77}]}".formatted(depot, etf));

        assertThat(jdbc.queryForObject("select amount from security_trades where owner_id = ?", String.class, user.getId()))
                .isEqualTo("100.00");
        assertThat(JsonPath.<Double>read(read("/api/wealth"), "$.depotList[0].cash")).isEqualTo(-100);
    }

    // --- Checks ---

    @Test
    void twoConfirmationsAtOnceBuyOnce() throws Exception {
        String key = planSince("MONTH", LocalDate.of(2026, 11, 1), 250);
        var both = new java.util.concurrent.CyclicBarrier(2);
        java.util.concurrent.Callable<Integer> confirm = () -> {
            both.await();
            return mockMvc.perform(post("/api/savings-plans/" + key + "/runs").contentType(MediaType.APPLICATION_JSON)
                    .content(run(FIRST, "DONE", buy(etf, "1")))).andReturn().getResponse().getStatus();
        };
        try (var pool = java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var answers = List.of(pool.submit(confirm), pool.submit(confirm));
            assertThat(List.of(answers.get(0).get(), answers.get(1).get())).containsExactlyInAnyOrder(200, 409);
        }
        assertThat(trades()).isEqualTo(1);
    }

    @Test
    void parallelChangesLeaveOneComingState() throws Exception {
        String key = planSince("MONTH", LocalDate.of(2026, 11, 1), 250);
        var all = new java.util.concurrent.CyclicBarrier(4);
        List<java.util.concurrent.Future<Integer>> answers = new java.util.ArrayList<>();
        try (var pool = java.util.concurrent.Executors.newFixedThreadPool(4)) {
            for (int i = 0; i < 4; i++) {
                int amount = 300 + i;
                answers.add(pool.submit(() -> {
                    all.await();
                    return mockMvc.perform(put("/api/savings-plans/" + key).contentType(MediaType.APPLICATION_JSON)
                            .content(plan("", "Sparplan", amount, "MONTH", LocalDate.of(2026, 11, 1), share(etf, amount))))
                            .andReturn().getResponse().getStatus();
                }));
            }
        }
        for (var answer : answers) {
            assertThat(answer.get()).isIn(200, 409);
        }
        assertThat(versions(key)).isEqualTo(2);
        assertThat(terms(JANUARY)).containsExactly("2027-01-01");
        // Amount and split come from the same request
        String plans = read("/api/savings-plans");
        assertThat(JsonPath.<List<Double>>read(plans, "$[0].next.split[*].amount"))
                .containsExactly(JsonPath.<Double>read(plans, "$[0].next.rate"));
    }

    @Test
    void aPriceBeyondAllLimitsIsRefused() throws Exception {
        send(400, post("/api/distribution/buys"),
                "{\"depotAccountId\": %d, \"buys\": [{\"assetId\": %d, \"amount\": 99999999.99, \"units\": 0.00000001}]}".formatted(depot, etf));
        String key = planSince("MONTH", LocalDate.of(2026, 11, 1), 99999999);
        send(400, post("/api/savings-plans/" + key + "/runs"), run(FIRST, "DONE", buy(etf, "0.00000001")));
        assertThat(trades()).isZero();
        assertThat(runs("2026-12-01")).containsExactly("2026-12-01 OPEN");
    }

    @Test
    void aRunOfAnArchivedDepotBuysNowhereElse() throws Exception {
        String key = planSince("MONTH", LocalDate.of(2026, 11, 1), 250);
        ok(post("/api/bank-accounts"), "{\"name\": \"Depot B\", \"role\": \"DEPOT\"}");
        jdbc.update("update bank_accounts set archived = true where id = ?", depot);

        String body = send(409, post("/api/savings-plans/" + key + "/runs"), run(FIRST, "DONE", buy(etf, "1")));

        assertThat(body).contains("Das Depot „Depot A“ ist archiviert");
        assertThat(trades()).isZero();
        assertThat(JsonPath.<String>read(read("/api/savings-plans"), "$[0].runs[0].depotName")).isEqualTo("Depot A");
        ok(post("/api/savings-plans/" + key + "/runs"), run(FIRST, "SKIPPED", ""));
    }

    @Test
    void aDepotHasToExistAndToBeInUse() throws Exception {
        long old = number(ok(post("/api/bank-accounts"), "{\"name\": \"Altes Depot\", \"role\": \"DEPOT\"}"), "$.id");
        jdbc.update("update bank_accounts set archived = true where id = ?", old);
        for (long id : List.of(old, 999999L, giro)) {
            String body = send(400, post("/api/distribution/buys"),
                    "{\"depotAccountId\": %d, \"buys\": [{\"assetId\": %d, \"amount\": 100, \"units\": 1}]}".formatted(id, etf));
            assertThat(JsonPath.<String>read(body, "$.errors[0].field")).isEqualTo("depotAccountId");
            body = send(400, post("/api/savings-plans"), plan("", "Neu", 100, "MONTH", today, share(etf, 10))
                    .replace("\"depotAccountId\": " + depot, "\"depotAccountId\": " + id));
            assertThat(JsonPath.<String>read(body, "$.errors[0].field")).isEqualTo("depotAccountId");
        }
        assertThat(trades()).isZero();
    }

    // --- R82 ---

    @Test
    void theOneTimeInvestmentBuysAllOrNothing() throws Exception {
        String buys = "{\"depotAccountId\": %d, \"buys\": [{\"assetId\": %d, \"amount\": 400, \"units\": 4}, {\"assetId\": %d, \"amount\": 100, \"units\": 2.5}]}";

        send(400, post("/api/distribution/buys"), buys.formatted(depot, etf, 999999));
        assertThat(trades()).isZero();
        send(400, post("/api/distribution/buys"), buys.formatted(giro, etf, bond));
        assertThat(trades()).isZero();

        send(204, post("/api/distribution/buys"), buys.formatted(depot, etf, bond));
        String wealth = read("/api/wealth");
        // Paid from the cash of the depot
        assertThat(JsonPath.<Double>read(wealth, "$.depotList[0].cash")).isEqualTo(-500);
        assertThat(JsonPath.<Double>read(wealth, "$.depotList[0].cost")).isEqualTo(500);
    }

    // --- decision 144: the role of the target account decides ---

    private long savings(String name) throws Exception {
        return number(ok(post("/api/bank-accounts"), "{\"name\": \"%s\", \"role\": \"SAVINGS\"}".formatted(name)), "$.id");
    }

    private String rateTo(long target, int day) throws Exception {
        return JsonPath.read(ok(post("/api/planned-items"), """
                {"name": "Notgroschen", "amount": 100, "saving": true, "accountId": %d, "rhythmUnit": "MONTH", "rhythmCount": 1,
                 "anchorDate": "%s", "validFrom": "%s", "entryMode": "MANUAL", "targetAccountId": %d}"""
                .formatted(giro, YearMonth.from(today).atDay(day), YearMonth.from(today), target)), "$.itemKey");
    }

    @Test
    void aSparrateToASavingsAccountIsSetAside() throws Exception {
        rateTo(savings("Tagesgeld"), 28);

        assertThat(read("/api/savings-plans")).isEqualTo("[]");
        String flow = read("/api/savings-plans/flow");
        assertThat(JsonPath.<Double>read(flow, "$.accounts")).isEqualTo(100);
        assertThat(JsonPath.<Double>read(flow, "$.plans")).isZero();
        assertThat(JsonPath.<String>read(flow, "$.accountList[0].name")).isEqualTo("Notgroschen");
        assertThat(JsonPath.<String>read(flow, "$.accountList[0].toAccount")).isEqualTo("Tagesgeld");
        assertThat(read("/api/saving-goals")).isEqualTo("[]");
    }

    @Test
    void theRoleOfTheTargetDecidesNotItsPresence() throws Exception {
        long account = savings("Konto X");
        rateTo(account, 28);
        ok(put("/api/bank-accounts/" + account),
                "{\"name\": \"Konto X\", \"role\": \"DEPOT\", \"defaultAccount\": false, \"archived\": false}");
        assertThat(JsonPath.<String>read(read("/api/savings-plans"), "$[0].depotName")).isEqualTo("Konto X");
        assertThat(JsonPath.<Double>read(read("/api/savings-plans/flow"), "$.plans")).isEqualTo(100);
    }

    @Test
    void investingASetAsideSparrateAndPuttingItBackChangesOnlyTheTarget() throws Exception {
        long savings = savings("Tagesgeld");
        String key = rateTo(savings, 28);
        YearMonth month = YearMonth.from(today);
        // Whether the change waits for the next month depends on the terms so far (R80), so the last version is looked at
        YearMonth later = month.plusMonths(3);

        ok(post("/api/savings-plans"), plan("\"itemKey\": \"%s\",".formatted(key), "Notgroschen", 100, "MONTH",
                month.atDay(28), share(etf, 100)));
        assertThat(item(later, key, "targetAccountId")).isEqualTo(String.valueOf(depot));

        for (long wrong : List.of(giro, depot, 999999L)) {
            String refused = send(400, delete("/api/savings-plans/" + key + "?targetAccountId=" + wrong), "");
            assertThat(JsonPath.<String>read(refused, "$.errors[0].field")).isEqualTo("targetAccountId");
        }
        ok(delete("/api/savings-plans/" + key + "?targetAccountId=" + savings), "");
        assertThat(item(later, key, "targetAccountId")).isEqualTo(String.valueOf(savings));
        assertThat(JsonPath.<Double>read(read("/api/savings-plans/flow"), "$.accounts")).isEqualTo(100);
    }

    @Test
    void aSavingsPlanEndsWhereTheSparrateGoesToASavingsAccount() throws Exception {
        long savings = savings("Tagesgeld");
        YearMonth month = YearMonth.from(today);
        String plans = ok(post("/api/savings-plans"), plan("", "Sparplan Welt", 100, "MONTH", month.atDay(28), share(etf, 100)));
        String key = JsonPath.read(plans, "$[0].itemKey");
        YearMonth next = month.plusMonths(1);
        int id = Integer.parseInt(item(month, key, "id"));
        ok(put("/api/planned-items/" + id), """
                {"name": "Sparplan Welt", "amount": 100, "saving": true, "accountId": %d, "rhythmUnit": "MONTH", "rhythmCount": 1,
                 "anchorDate": "%s", "validFrom": "%s", "entryMode": "MANUAL", "targetAccountId": %d}"""
                .formatted(giro, month.atDay(28), next, savings));

        String list = read("/api/savings-plans");
        assertThat(JsonPath.<String>read(list, "$[0].until")).isEqualTo(month.toString());
        assertThat(JsonPath.<Object>read(list, "$[0].next")).isNull();
        setToday(next.atEndOfMonth());
        assertThat(read("/api/savings-plans")).doesNotContain("\"date\":\"" + next.atDay(28));
        assertThat(JsonPath.<Double>read(read("/api/savings-plans/flow"), "$.plans")).isZero();
    }
}
