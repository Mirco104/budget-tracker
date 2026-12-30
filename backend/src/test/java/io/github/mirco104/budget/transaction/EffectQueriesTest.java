package io.github.mirco104.budget.transaction;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import io.github.mirco104.budget.TestUsers;
import io.github.mirco104.budget.user.User;
import io.github.mirco104.budget.user.UserService;
import jakarta.persistence.EntityManagerFactory;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.context.WebApplicationContext;

/**
 * The questions the booking dialog asks while typing must not get slower with every booking: the number of queries stays
 * the same with few and with many years. Set -Dperf.bookings=10000 to measure the time as well.
 */
@SpringBootTest
class EffectQueriesTest {

    private static final Logger LOG = LoggerFactory.getLogger(EffectQueriesTest.class);

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private UserService userService;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private EntityManagerFactory entityManagerFactory;

    private MockMvc mockMvc;
    private User user;
    private long giro;
    private long tagesgeld;
    private long goal;
    private long category;
    private long variable;

    @BeforeEach
    void createPlan() throws Exception {
        user = TestUsers.create(userService, "person-q@example.test");
        mockMvc = TestUsers.mockMvcFor(context, user);
        giro = id(perform(get("/api/bank-accounts")), "$[0].id");
        tagesgeld = id(send(post("/api/bank-accounts"), "{\"name\": \"Tagesgeld\", \"role\": \"SAVINGS\"}"), "$.id");
        send(post("/api/bank-accounts/" + giro + "/balances"),
                "{\"date\": \"%s\", \"amount\": 3000}".formatted(LocalDate.now().minusYears(5)));
        send(post("/api/bank-accounts/" + tagesgeld + "/balances"),
                "{\"date\": \"%s\", \"amount\": 5000}".formatted(LocalDate.now()));
        List<Integer> categories = JsonPath.read(perform(get("/api/categories")
                .param("month", YearMonth.now().toString())), "$[*].id");
        category = categories.get(0);
        variable = categories.get(1);
        goal = id(send(post("/api/saving-goals"),
                "{\"name\": \"Urlaub\", \"accountId\": %d, \"reserved\": 1000}".formatted(tagesgeld)), "$.id");
        item("Miete", -900, category, 1, "");
        item("Kfz-Versicherung", -600, category, 12, "");
        item("Rundfunk", -55, category, 3, "");
        item("Sparrate", -100, null, 1, ", \"saving\": true, \"targetAccountId\": %d, \"savingGoalId\": %d"
                .formatted(tagesgeld, goal));
    }

    @AfterEach
    void deleteUser() throws Exception {
        mockMvc.perform(delete("/api/account").contentType(MediaType.APPLICATION_JSON)
                .content("{\"password\": \"%s\"}".formatted(TestUsers.PASSWORD))).andExpect(status().isNoContent());
    }

    @Test
    void theNumberOfQueriesDoesNotGrowWithTheBookings() throws Exception {
        bookings(12, 5);
        String budget = expense("");
        String fromGoal = expense(", \"savingGoalId\": " + goal);
        long effect = queries("/api/transactions/effect", budget);
        long effectOfGoal = queries("/api/transactions/effect", fromGoal);
        long choices = queries("/api/pots/choices?date=" + LocalDate.now(), null);

        bookings(60, Math.max(8, Integer.getInteger("perf.bookings", 0) / 60));

        assertThat(queries("/api/transactions/effect", budget)).isLessThanOrEqualTo(effect);
        assertThat(queries("/api/transactions/effect", fromGoal)).isLessThanOrEqualTo(effectOfGoal);
        assertThat(queries("/api/pots/choices?date=" + LocalDate.now(), null)).isLessThanOrEqualTo(choices);
    }

    private long queries(String url, String body) throws Exception {
        Statistics statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        statistics.setStatisticsEnabled(true);
        long millis = Long.MAX_VALUE;
        for (int i = 0; i < 4; i++) {
            statistics.clear();
            long start = System.nanoTime();
            mockMvc.perform(body == null ? get(url) : post(url).contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isOk());
            millis = Math.min(millis, (System.nanoTime() - start) / 1_000_000);
        }
        long count = statistics.getPrepareStatementCount();
        LOG.info("{} {} bookings: {} queries, {} ms, {}", url, jdbc.queryForObject(
                "select count(*) from transactions where owner_id = ?", Long.class, user.getId()), count, millis, body);
        return count;
    }

    // Straight into the table: per month a rent, a transfer pair for the goal and variable expenses
    private void bookings(int months, int perMonth) {
        jdbc.update("delete from item_terms where owner_id = ?", user.getId());
        jdbc.update("update transactions set transfer_peer_id = null where owner_id = ?", user.getId());
        jdbc.update("delete from transactions where owner_id = ?", user.getId());
        List<Object[]> rows = new ArrayList<>();
        for (int m = 0; m < months; m++) {
            LocalDate first = YearMonth.now().minusMonths(m).atDay(1);
            rows.add(row("-900", "Miete", first, category, giro, false));
            rows.add(row("-100", "Sparrate " + m, first, null, giro, true));
            rows.add(row("100", "Sparrate " + m, first, null, tagesgeld, true));
            for (int i = 0; i < perMonth; i++) {
                rows.add(row("-12.50", "Einkauf " + i, first, variable, giro, false));
            }
        }
        jdbc.batchUpdate("""
                insert into transactions (owner_id, amount, description, booking_date, category_id, account_id, transfer,
                    saving, auto, no_reserve) values (?, ?, ?, ?, ?, ?, ?, ?, false, false)
                """, rows);
        jdbc.update("""
                update transactions set transfer_peer_id = (select p.id from transactions p where p.owner_id = transactions.owner_id
                    and p.transfer = true and p.description = transactions.description and p.id <> transactions.id)
                where owner_id = ? and transfer = true
                """, user.getId());
    }

    private Object[] row(String amount, String description, LocalDate date, Long categoryId, long account, boolean transfer) {
        return new Object[] {user.getId(), new BigDecimal(amount), description, date, categoryId, account, transfer,
                transfer && amount.startsWith("-")};
    }

    private String expense(String more) {
        return "{\"amount\": -20, \"description\": \"Kino\", \"date\": \"%s\", \"categoryId\": %d%s}"
                .formatted(LocalDate.now(), variable, more);
    }

    private void item(String name, int amount, Long categoryId, int months, String more) throws Exception {
        send(post("/api/planned-items"), """
                {"name": "%s", "amount": %d, "categoryId": %d, "rhythmUnit": "MONTH", "rhythmCount": %d,
                 "anchorDate": "%s", "validFrom": "%s", "entryMode": "MANUAL"%s}
                """.formatted(name, amount, categoryId, months, YearMonth.now().minusMonths(60).atDay(1),
                YearMonth.now().minusMonths(60), more));
    }

    private String send(MockHttpServletRequestBuilder request, String body) throws Exception {
        return perform(request.contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private String perform(MockHttpServletRequestBuilder request) throws Exception {
        return mockMvc.perform(request).andExpect(status().is2xxSuccessful()).andReturn().getResponse().getContentAsString();
    }

    private static long id(String json, String path) {
        return ((Number) JsonPath.read(json, path)).longValue();
    }
}
