package io.github.mirco104.budget.plan;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import io.github.mirco104.budget.TestUsers;
import io.github.mirco104.budget.user.UserService;
import java.time.Clock;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.context.WebApplicationContext;

/**
 * The terms as in production: without a transaction around the test the response is built after the session is closed,
 * so an association the query does not fetch fails here and nowhere else. Own database, the bookings stay in it.
 */
@SpringBootTest(properties = "spring.datasource.url="
        + "jdbc:h2:mem:terms-outside-transaction;DB_CLOSE_DELAY=-1;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH")
@DirtiesContext
class TermsOutsideTransactionTest {

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private UserService userService;

    @Autowired
    private Clock clock;

    @Test
    void listsTheOpenTermOfASavingItemWithDepot() throws Exception {
        MockMvc mockMvc = TestUsers.mockMvcFor(context, TestUsers.create(userService, "person-o@example.test"));
        LocalDate today = LocalDate.now(clock);
        int giro = create(mockMvc, post("/api/bank-accounts"), "{\"name\": \"Giro\"}");
        int depot = create(mockMvc, post("/api/bank-accounts"), "{\"name\": \"Depot\", \"role\": \"DEPOT\"}");
        create(mockMvc, post("/api/planned-items"), """
                {"name": "Sparplan Welt", "amount": 250, "saving": true, "accountId": %d, "targetAccountId": %d,
                 "rhythmUnit": "MONTH", "rhythmCount": 1, "anchorDate": "%s", "validFrom": "%s", "entryMode": "TICK"}"""
                .formatted(giro, depot, today, today.toString().substring(0, 7)));

        String terms = mockMvc.perform(get("/api/terms").param("from", today.toString()).param("to", today.toString()))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

        assertThat((Integer) JsonPath.read(terms, "$[0].targetAccountId")).isEqualTo(depot);
    }

    private static int create(MockMvc mockMvc, MockHttpServletRequestBuilder request, String body) throws Exception {
        return JsonPath.read(mockMvc.perform(request.contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().is2xxSuccessful()).andReturn().getResponse().getContentAsString(), "$.id");
    }

    /** Only the subcategory is used, so nothing else loads its parent for the path. */
    @Test
    void everyPageLoadsWithAnItemInASubcategoryOnly() throws Exception {
        MockMvc mockMvc = TestUsers.mockMvcFor(context, TestUsers.create(userService, "person-q@example.test"));
        LocalDate today = LocalDate.now(clock);
        String month = today.toString().substring(0, 7);
        int giro = create(mockMvc, post("/api/bank-accounts"), "{\"name\": \"Giro\"}");
        int parent = create(mockMvc, post("/api/categories"), "{\"name\": \"Oben\"}");
        int child = create(mockMvc, post("/api/categories"), "{\"name\": \"Unten\", \"parentId\": %d}".formatted(parent));
        create(mockMvc, post("/api/planned-items"), """
                {"name": "Miete", "amount": -700, "categoryId": %d, "accountId": %d,
                 "rhythmUnit": "MONTH", "rhythmCount": 1, "anchorDate": "%s", "validFrom": "%s", "entryMode": "TICK"}"""
                .formatted(child, giro, today, month));

        create(mockMvc, post("/api/planned-items"), """
                {"name": "Versicherung", "amount": -120, "categoryId": %d, "accountId": %d,
                 "rhythmUnit": "MONTH", "rhythmCount": 12, "anchorDate": "%s", "validFrom": "%s", "entryMode": "TICK"}"""
                .formatted(child, giro, today.plusMonths(3), month));

        String terms = mockMvc.perform(get("/api/terms").param("from", today.toString()).param("to", today.toString()))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat((String) JsonPath.read(terms, "$[0].categoryName")).isEqualTo("Oben › Unten");
        mockMvc.perform(get("/api/terms/match").param("date", today.toString()).param("amount", "-700")
                .param("description", "Miete").param("categoryId", String.valueOf(child))).andExpect(status().isOk());
        create(mockMvc, post("/api/transactions"), """
                {"date": "%s", "amount": -5, "categoryId": %d, "accountId": %d, "description": "Kleines"}"""
                .formatted(today, child, giro));
        for (String path : java.util.List.of("/api/plan?month=" + month, "/api/plan/suggestions",
                "/api/plan/budget-suggestions", "/api/accounts/forecast", "/api/account/export", "/api/evaluation",
                "/api/evaluation/spending", "/api/evaluation/bookings?category=" + parent, "/api/evaluation/plan", "/api/reserves",
                "/api/history", "/api/pots/choices?date=" + today, "/api/transactions?month=" + month,
                "/api/dashboard?month=" + month, "/api/notifications", "/api/categories")) {
            int status = mockMvc.perform(get(path)).andReturn().getResponse().getStatus();
            assertThat(status).as(path).isEqualTo(200);
        }
    }

    /** Issue #317: requests at the same time give one category, also below another one. */
    @Test
    void theSameCategoryAtTheSameTimeIsCreatedOnce() throws Exception {
        MockMvc mockMvc = TestUsers.mockMvcFor(context, TestUsers.create(userService, "person-r@example.test"));
        int parent = create(mockMvc, post("/api/categories"), "{\"name\": \"Oben\"}");
        for (String body : java.util.List.of("{\"name\": \"Gleich\"}",
                "{\"name\": \"Gleich\", \"parentId\": %d}".formatted(parent))) {
            try (var threads = java.util.concurrent.Executors.newFixedThreadPool(6)) {
                java.util.concurrent.CountDownLatch start = new java.util.concurrent.CountDownLatch(1);
                java.util.concurrent.Callable<Integer> call = () -> {
                    start.await();
                    return create(mockMvc, post("/api/categories"), body);
                };
                var results = java.util.stream.Stream.generate(() -> threads.submit(call)).limit(6).toList();
                start.countDown();
                java.util.Set<Integer> ids = new java.util.HashSet<>();
                for (var result : results) {
                    ids.add(result.get());
                }
                assertThat(ids).hasSize(1);
            }
        }
    }

    /** A double click: one booking, the second request is told so. */
    @Test
    void tickingOffTwiceAtTheSameTimeBooksOnce() throws Exception {
        MockMvc mockMvc = TestUsers.mockMvcFor(context, TestUsers.create(userService, "person-p@example.test"));
        LocalDate today = LocalDate.now(clock);
        int giro = create(mockMvc, post("/api/bank-accounts"), "{\"name\": \"Giro\"}");
        int depot = create(mockMvc, post("/api/bank-accounts"), "{\"name\": \"Depot\", \"role\": \"DEPOT\"}");
        int item = create(mockMvc, post("/api/planned-items"), """
                {"name": "Sparplan Welt", "amount": 250, "saving": true, "accountId": %d, "targetAccountId": %d,
                 "rhythmUnit": "MONTH", "rhythmCount": 1, "anchorDate": "%s", "validFrom": "%s", "entryMode": "TICK"}"""
                .formatted(giro, depot, today, today.toString().substring(0, 7)));

        java.util.concurrent.CountDownLatch start = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.Callable<Integer> tick = () -> {
            start.await();
            return mockMvc.perform(post("/api/terms/paid").contentType(MediaType.APPLICATION_JSON)
                    .content("{\"itemId\": %d, \"date\": \"%s\"}".formatted(item, today))).andReturn().getResponse().getStatus();
        };
        try (var threads = java.util.concurrent.Executors.newFixedThreadPool(4)) {
            var results = java.util.stream.Stream.generate(() -> threads.submit(tick)).limit(4).toList();
            start.countDown();
            java.util.List<Integer> statuses = new java.util.ArrayList<>();
            for (var result : results) {
                statuses.add(result.get());
            }
            assertThat(statuses).containsExactlyInAnyOrder(201, 409, 409, 409);
        }
        String booked = mockMvc.perform(get("/api/transactions").param("from", today.toString()).param("to", today.toString()))
                .andReturn().getResponse().getContentAsString();
        assertThat(JsonPath.<java.util.List<Object>>read(booked, "$")).hasSize(2);
    }
}
