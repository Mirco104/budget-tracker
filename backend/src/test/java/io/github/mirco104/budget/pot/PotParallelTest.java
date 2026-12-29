package io.github.mirco104.budget.pot;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.jayway.jsonpath.JsonPath;
import io.github.mirco104.budget.TestUsers;
import io.github.mirco104.budget.user.UserService;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.context.WebApplicationContext;

/** Decision 184: several clicks or tabs at the same time. Own database, the requests commit. */
@SpringBootTest(properties = "spring.datasource.url="
        + "jdbc:h2:mem:pot-parallel;DB_CLOSE_DELAY=-1;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH")
@DirtiesContext
class PotParallelTest {

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private UserService userService;

    @Autowired
    private Clock clock;

    private MockMvc mockMvc;
    private LocalDate today;
    private int giro;
    private int category;

    @BeforeEach
    void signIn() throws Exception {
        mockMvc = TestUsers.mockMvcFor(context, TestUsers.create(userService, "person-" + System.nanoTime() + "@example.test"));
        today = LocalDate.now(clock);
        giro = JsonPath.read(read("/api/bank-accounts"), "$[0].id");
        category = JsonPath.read(read("/api/categories"), "$[0].id");
    }

    @Test
    void parallelRefundsBookOneTransfer() throws Exception {
        int savings = id("/api/bank-accounts", "{\"name\": \"Tagesgeld\", \"role\": \"SAVINGS\"}");
        int goal = id("/api/saving-goals", "{\"name\": \"Urlaub\", \"accountId\": %d, \"opening\": 500}".formatted(savings));
        id("/api/transactions", """
                {"amount": -480, "description": "Flug", "date": "%s", "categoryId": %d, "accountId": %d, "savingGoalId": %d}"""
                .formatted(today, category, giro, goal));

        List<Integer> statuses = parallel("/api/pots/refunds",
                "{\"fromAccountId\": %d, \"toAccountId\": %d, \"book\": true}".formatted(savings, giro));

        // The expense and both sides of one transfer; the later requests find nothing open any more
        assertThat(JsonPath.<List<Object>>read(read("/api/transactions?month=" + YearMonth.from(today)), "$")).hasSize(3);
        assertThat(statuses).containsOnly(200, 400).containsOnlyOnce(200);
    }

    @Test
    void parallelClosingsOfAMonthAllSucceed() throws Exception {
        YearMonth last = YearMonth.from(today).minusMonths(1);
        id("/api/transactions", """
                {"amount": 900, "description": "Gehalt", "date": "%s", "categoryId": %d, "accountId": %d}"""
                .formatted(last.atDay(1), category, giro));
        int goal = id("/api/saving-goals", "{\"name\": \"Urlaub\"}");

        assertThat(parallel("/api/month-closings/" + last, "{\"savingGoalId\": %d}".formatted(goal))).containsOnly(200);

        assertThat(JsonPath.<Double>read(read("/api/saving-goals"), "$[0].saved")).isEqualTo(900.0);
    }

    private List<Integer> parallel(String url, String body) throws Exception {
        List<Integer> statuses = new ArrayList<>();
        CountDownLatch start = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(6)) {
            List<Future<Integer>> results = new ArrayList<>();
            for (int i = 0; i < 6; i++) {
                results.add(pool.submit(() -> {
                    start.await();
                    return mockMvc.perform(post(url).contentType(MediaType.APPLICATION_JSON).content(body))
                            .andReturn().getResponse().getStatus();
                }));
            }
            start.countDown();
            for (Future<Integer> result : results) {
                statuses.add(result.get());
            }
        }
        return statuses;
    }

    private int id(String url, String body) throws Exception {
        var response = mockMvc.perform(post(url).contentType(MediaType.APPLICATION_JSON).content(body)).andReturn().getResponse();
        assertThat(response.getStatus()).isEqualTo(201);
        return JsonPath.read(response.getContentAsString(), "$.id");
    }

    private String read(String url) throws Exception {
        return mockMvc.perform(get(url)).andReturn().getResponse().getContentAsString();
    }
}
