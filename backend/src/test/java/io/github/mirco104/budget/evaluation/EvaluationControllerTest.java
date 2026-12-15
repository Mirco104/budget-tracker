package io.github.mirco104.budget.evaluation;

import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.github.mirco104.budget.TestUsers;
import io.github.mirco104.budget.category.CategoryRepository;
import io.github.mirco104.budget.user.User;
import io.github.mirco104.budget.user.UserRepository;
import io.github.mirco104.budget.user.UserService;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

/** US46, R41 to R46: the endpoints of the Auswertung per stage, scoped to the signed-in user (R15). */
@SpringBootTest
@Transactional
class EvaluationControllerTest {

    /** Today is 2026-12-06, so October and November are past months. */
    @TestConfiguration
    static class FixedClock {
        @Bean
        @Primary
        Clock testClock() {
            return Clock.fixed(LocalDate.of(2026, 12, 6).atStartOfDay(ZoneId.of("Europe/Berlin")).toInstant(),
                    ZoneId.of("Europe/Berlin"));
        }
    }

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private UserService userService;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private CategoryRepository categoryRepository;

    private MockMvc mockMvc;
    private User user;

    @BeforeEach
    void signIn() throws Exception {
        user = TestUsers.create(userService, "evaluation-a@example.test");
        user.changeIstStage(4);
        userRepository.save(user);
        mockMvc = TestUsers.mockMvcFor(context, user);
        postTransaction("3000.00", "Gehalt", "2026-10-01", categoryId(user, "Gehalt/Lohn (netto)"));
        postTransaction("3000.00", "Gehalt", "2026-11-01", categoryId(user, "Gehalt/Lohn (netto)"));
        postTransaction("-50.00", "Einkauf", "2026-10-02", categoryId(user, "Lebensmittel"));
        postTransaction("-30.00", "Einkauf", "2026-11-03", categoryId(user, "Lebensmittel"));
        postTransaction("-12.00", "Kino", "2026-12-02", categoryId(user, "Freizeit"));
    }

    @Test
    void rueckblickWithAveragesHistoryCategoriesAndFlows() throws Exception {
        mockMvc.perform(get("/api/evaluation").param("from", "2026-10").param("to", "2026-11"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.months").value(2))
                .andExpect(jsonPath("$.requestedMonths").value(2))
                .andExpect(jsonPath("$.averages.income").value(3000.00))
                .andExpect(jsonPath("$.averages.expenses").value(40.00))
                .andExpect(jsonPath("$.averages.variable").value(40.00))
                .andExpect(jsonPath("$.history", hasSize(2)))
                .andExpect(jsonPath("$.history[0].rest").value(2950.00))
                // No booking before October: no comparison
                .andExpect(jsonPath("$.previous").doesNotExist())
                .andExpect(jsonPath("$.expenses[0].name").value("Lebensmittel"))
                .andExpect(jsonPath("$.expenses[0].averageVariable").value(40.00))
                .andExpect(jsonPath("$.income[0].average").value(3000.00))
                // Stage 4: variable per category
                .andExpect(jsonPath("$.flows.variable[0].name").value("Lebensmittel"))
                .andExpect(jsonPath("$.insights[0].type").value("SAVING_RATE"));
    }

    @Test
    void theDefaultPeriodIsTheTwelveMonthsBeforeTheCurrentMonth() throws Exception {
        mockMvc.perform(get("/api/evaluation"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.from").value("2025-12"))
                .andExpect(jsonPath("$.to").value("2026-11"))
                .andExpect(jsonPath("$.months").value(2))
                .andExpect(jsonPath("$.requestedMonths").value(12));
    }

    @Test
    void thePeriodIsCheckedLikeTheLookBack() throws Exception {
        mockMvc.perform(get("/api/evaluation").param("from", "2026-10").param("to", "2027-01"))
                .andExpect(status().isBadRequest());
        // Ticket #244: the current month can be evaluated, also in Ausgaben and Kategorien
        mockMvc.perform(get("/api/evaluation").param("from", "2026-10").param("to", "2026-12"))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/evaluation/spending").param("from", "2026-10").param("to", "2026-12"))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/evaluation").param("from", "2026-10"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/evaluation/spending").param("from", "2026-11").param("to", "2026-10"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void spendingWithTheCurrentMonthAsCompareMonth() throws Exception {
        mockMvc.perform(get("/api/evaluation/spending").param("from", "2026-10").param("to", "2026-11"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.count").value(2))
                .andExpect(jsonPath("$.total").value(80.00))
                // Without a counterparty the description names the expense (R45)
                .andExpect(jsonPath("$.counterparties[0].name").value("Einkauf"))
                .andExpect(jsonPath("$.counterparties[0].categoryName").value("Lebensmittel"))
                .andExpect(jsonPath("$.course.month").value("2026-12"))
                .andExpect(jsonPath("$.course.running").value(true))
                .andExpect(jsonPath("$.course.days[1].compare").value(12.00))
                .andExpect(jsonPath("$.course.days[6].compare").doesNotExist());
    }

    @Test
    void theCompareMonthIsACountedMonthOfThePeriod() throws Exception {
        mockMvc.perform(get("/api/evaluation/spending").param("from", "2026-10").param("to", "2026-11")
                        .param("compare", "2026-10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.course.running").value(false))
                .andExpect(jsonPath("$.course.days[30].compare").value(50.00));
        mockMvc.perform(get("/api/evaluation/spending").param("from", "2026-10").param("to", "2026-11")
                        .param("compare", "2026-05"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void newestBookingsOfACategory() throws Exception {
        mockMvc.perform(get("/api/evaluation/bookings").param("from", "2026-10").param("to", "2026-11")
                        .param("category", String.valueOf(categoryId(user, "Lebensmittel"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.count").value(2))
                .andExpect(jsonPath("$.bookings[0].date").value("2026-11-03"))
                .andExpect(jsonPath("$.bookings[0].amount").value(-30.00))
                .andExpect(jsonPath("$.bookings[0].fix").value(false));
        mockMvc.perform(get("/api/evaluation/bookings").param("from", "2026-10").param("to", "2026-11")
                        .param("category", "none"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.count").value(0));
        mockMvc.perform(get("/api/evaluation/bookings").param("from", "2026-10").param("to", "2026-11")
                        .param("category", String.valueOf(categoryId(user, "Gehalt/Lohn (netto)")))
                        .param("kind", "income"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.count").value(2));
        mockMvc.perform(get("/api/evaluation/bookings").param("category", "none").param("kind", "other"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void anotherUsersCategoryIsNotFoundAndTheirBookingsDoNotCount() throws Exception {
        User other = TestUsers.create(userService, "evaluation-b@example.test");
        MockMvc otherMvc = TestUsers.mockMvcFor(context, other);

        otherMvc.perform(get("/api/evaluation/bookings").param("category",
                        String.valueOf(categoryId(user, "Lebensmittel"))))
                .andExpect(status().isNotFound());
        otherMvc.perform(get("/api/evaluation").param("from", "2026-10").param("to", "2026-11"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.months").value(0))
                .andExpect(jsonPath("$.averages").doesNotExist());
    }

    @Test
    void planOfTheCurrentMonthWithTwelveForecastMonths() throws Exception {
        mockMvc.perform(get("/api/evaluation/plan"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.month").value("2026-12"))
                .andExpect(jsonPath("$.forecast", hasSize(12)))
                .andExpect(jsonPath("$.forecast[0].month").value("2026-12"));
    }

    private void postTransaction(String amount, String description, String date, long categoryId) throws Exception {
        mockMvc.perform(post("/api/transactions")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"amount": %s, "description": "%s", "date": "%s", "categoryId": %d}
                                """.formatted(amount, description, date, categoryId)))
                .andExpect(status().isCreated());
    }

    private long categoryId(User owner, String name) {
        return categoryRepository.findAllByOwner(owner).stream()
                .filter(c -> c.getName().equals(name))
                .findFirst().orElseThrow()
                .getId();
    }
}
