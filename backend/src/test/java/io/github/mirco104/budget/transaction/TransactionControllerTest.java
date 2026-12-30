package io.github.mirco104.budget.transaction;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import io.github.mirco104.budget.TestUsers;
import io.github.mirco104.budget.category.CategoryRepository;
import io.github.mirco104.budget.user.User;
import io.github.mirco104.budget.user.UserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

@SpringBootTest
@Transactional
class TransactionControllerTest {

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private UserService userService;

    private MockMvc mockMvc;
    private User user;

    @BeforeEach
    void signIn() {
        user = TestUsers.create(userService, "person-b@example.test");
        mockMvc = TestUsers.mockMvcFor(context, user);
    }

    @Autowired
    private CategoryRepository categoryRepository;

    // --- POST /api/transactions (US3): success ---

    @Test
    void storesSignedAmounts() throws Exception {
        postTransaction(body("-45.99", "Tanken", "2026-10-05", categoryId("Mobilität")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.amount").value(-45.99));
        postTransaction(body("30", "Erstattung", "2026-10-06", categoryId("Lebensmittel")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.amount").value(30.00));
    }

    // 27f4: the quick choice "Gesamt" asks for the first and the last booking day, at most 10 years
    @Test
    void theRangeGoesFromTheFirstToTheLastBookingForAtMostTenYears() throws Exception {
        mockMvc.perform(get("/api/transactions/range"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.from").value(nullValue()));
        postTransaction(body("-10", "Kino", "2026-10-05", categoryId("Freizeit"))).andExpect(status().isCreated());
        postTransaction(body("-20", "Alt", "2014-03-01", categoryId("Freizeit"))).andExpect(status().isCreated());
        postTransaction(body("-30", "Später", "2026-12-24", categoryId("Freizeit"))).andExpect(status().isCreated());

        mockMvc.perform(get("/api/transactions/range"))
                .andExpect(jsonPath("$.from").value("2016-12-25"))
                .andExpect(jsonPath("$.to").value("2026-12-24"));
    }

    @Test
    void acceptsDescriptionWithExactly100Characters() throws Exception {
        postTransaction(body("10", "x".repeat(100), "2026-10-05", categoryId("Freizeit")))
                .andExpect(status().isCreated());
    }

    @Test
    void trimsDescription() throws Exception {
        postTransaction(body("10", "  Kino  ", "2026-10-05", categoryId("Freizeit")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.description").value("Kino"));
    }

    /** #301 (P1, R2, R59): the net per category of the counted bookings gives the income and expenses of the overview. */
    @Test
    void theCountedBookingsOfAMonthGiveTheSumsOfTheOverview() throws Exception {
        String savings = mockMvc.perform(post("/api/bank-accounts").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\": \"Tagesgeld\", \"role\": \"SAVINGS\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        int savingsId = com.jayway.jsonpath.JsonPath.read(savings, "$.id");
        long food = categoryId("Lebensmittel");
        String onSavings = "{\"amount\": %s, \"description\": \"%s\", \"date\": \"2026-10-20\", \"accountId\": %d, \"categoryId\": %d}";
        postTransaction(body("2000", "Lohn", "2026-10-01", categoryId("Gehalt/Lohn (netto)"))).andExpect(status().isCreated());
        postTransaction(body("-100", "Markt", "2026-10-05", food)).andExpect(status().isCreated());
        postTransaction(body("30", "Erstattung", "2026-10-06", food)).andExpect(jsonPath("$.counted").value(true));
        postTransaction(onSavings.formatted("5.50", "Zinsen", savingsId, categoryId("Gehalt/Lohn (netto)")))
                .andExpect(jsonPath("$.counted").value(false));
        postTransaction(onSavings.formatted("-2", "Steuer", savingsId, food)).andExpect(jsonPath("$.counted").value(true));
        postTransaction("{\"amount\": -50, \"description\": \"Umbuchung\", \"date\": \"2026-10-21\", \"transfer\": true}")
                .andExpect(jsonPath("$.counted").value(false))
                .andExpect(jsonPath("$.calculationCategoryId").value(nullValue()));

        String list = mockMvc.perform(get("/api/transactions").param("month", "2026-10"))
                .andReturn().getResponse().getContentAsString();
        java.util.Map<Object, java.math.BigDecimal> nets = new java.util.HashMap<>();
        for (java.util.Map<String, Object> t : com.jayway.jsonpath.JsonPath
                .<java.util.List<java.util.Map<String, Object>>>read(list, "$[?(@.counted == true)]")) {
            nets.merge(t.get("calculationCategoryId"), new java.math.BigDecimal(t.get("amount").toString()),
                    java.math.BigDecimal::add);
        }
        double income = nets.values().stream().mapToDouble(n -> Math.max(0, n.doubleValue())).sum();
        double expenses = nets.values().stream().mapToDouble(n -> Math.max(0, -n.doubleValue())).sum();
        mockMvc.perform(get("/api/dashboard").param("month", "2026-10"))
                .andExpect(jsonPath("$.incomeTotal").value(2000.00)).andExpect(jsonPath("$.incomeTotal").value(income))
                .andExpect(jsonPath("$.expenses.actual").value(72.00)).andExpect(jsonPath("$.expenses.actual").value(expenses));
    }

    // --- POST /api/transactions (US3): validation ---

    @ParameterizedTest
    @ValueSource(strings = {"0", "0.00", "-0", "1.234", "-1.234"})
    void rejectsInvalidAmount(String amount) throws Exception {
        postTransaction(body(amount, "Test", "2026-10-05", categoryId("Freizeit")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Ungültige Anfrage"))
                .andExpect(jsonPath("$.errors[0].field").value("amount"));
    }

    @Test
    void rejectsMissingAmount() throws Exception {
        postTransaction("{\"description\": \"Test\", \"date\": \"2026-10-05\", \"categoryId\": "
                + categoryId("Freizeit") + "}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("amount"))
                .andExpect(jsonPath("$.errors[0].message").value("Der Betrag ist Pflicht."));
    }

    @Test
    void rejectsBlankDescription() throws Exception {
        postTransaction(body("10", "   ", "2026-10-05", categoryId("Freizeit")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("description"));
    }

    @Test
    void rejectsDescriptionLongerThan100Characters() throws Exception {
        postTransaction(body("10", "x".repeat(101), "2026-10-05", categoryId("Freizeit")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("description"))
                .andExpect(jsonPath("$.errors[0].message")
                        .value("Die Beschreibung darf höchstens 100 Zeichen lang sein."));
    }

    @Test
    void rejectsMissingDate() throws Exception {
        postTransaction("{\"amount\": 10, \"description\": \"Test\", \"categoryId\": "
                + categoryId("Freizeit") + "}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("date"));
    }

    @Test
    void acceptsABookingWithoutCategory() throws Exception {
        // R37: a booking that is no transfer may be without a category
        postTransaction("{\"amount\": 10, \"description\": \"Test\", \"date\": \"2026-10-05\"}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.categoryId").doesNotExist())
                .andExpect(jsonPath("$.transfer").value(false));
    }

    @Test
    void rejectsUnknownCategory() throws Exception {
        postTransaction(body("10", "Test", "2026-10-05", 999_999))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors", hasSize(1)))
                .andExpect(jsonPath("$.errors[0].field").value("categoryId"))
                .andExpect(jsonPath("$.errors[0].message").value("Die Kategorie existiert nicht."));
    }

    @Test
    void rejectsZeroAmountWithMessage() throws Exception {
        postTransaction(body("0", "Test", "2026-10-05", categoryId("Freizeit")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("amount"))
                .andExpect(jsonPath("$.errors[0].message").value("Der Betrag darf nicht 0 sein."));
    }

    // --- GET /api/transactions?month= ---

    @Test
    void listsOnlyTransactionsOfTheMonthNewestFirst() throws Exception {
        long categoryId = categoryId("Freizeit");
        create(body("1", "September", "2026-09-30", categoryId));
        create(body("2", "Oktober Anfang", "2026-10-01", categoryId));
        create(body("3", "Oktober Ende", "2026-10-31", categoryId));
        create(body("4", "November", "2026-11-01", categoryId));

        mockMvc.perform(get("/api/transactions").param("month", "2026-10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[0].description").value("Oktober Ende"))
                .andExpect(jsonPath("$[1].description").value("Oktober Anfang"));
    }

    @Test
    void returnsEmptyListForMonthWithoutTransactions() throws Exception {
        mockMvc.perform(get("/api/transactions").param("month", "2030-01"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(0)));
    }

    // Without month and period it asks for the month, the short form (US26)
    @Test
    void rejectsMissingMonth() throws Exception {
        mockMvc.perform(get("/api/transactions"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Der Parameter 'month' fehlt."));
    }

    @ParameterizedTest
    @ValueSource(strings = {"2026-13", "abc", "2026-10-01"})
    void rejectsInvalidMonth(String month) throws Exception {
        mockMvc.perform(get("/api/transactions").param("month", month))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Ungültige Anfrage"));
    }

    // --- GET /api/transactions?from=&to= (US26) ---

    @Test
    void listsTransactionsOfAPeriodIncludingBothDaysNewestFirst() throws Exception {
        long categoryId = categoryId("Freizeit");
        create(body("-1", "Davor", "2026-08-14", categoryId));
        create(body("-2", "Erster Tag", "2026-08-15", categoryId));
        create(body("-3", "Mitte", "2026-09-30", categoryId));
        create(body("-4", "Letzter Tag", "2026-10-10", categoryId));
        create(body("-5", "Danach", "2026-10-11", categoryId));

        mockMvc.perform(get("/api/transactions").param("from", "2026-08-15").param("to", "2026-10-10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].description", contains("Letzter Tag", "Mitte", "Erster Tag")));
    }

    @Test
    void acceptsASingleDay() throws Exception {
        long categoryId = categoryId("Freizeit");
        create(body("-1", "Heute", "2026-10-10", categoryId));
        create(body("-1", "Morgen", "2026-10-11", categoryId));

        mockMvc.perform(get("/api/transactions").param("from", "2026-10-10").param("to", "2026-10-10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].description", contains("Heute")));
    }

    // "mehr als 10 Jahre" is 400: exactly 10 years (to before from + 10 years) is the longest period
    @Test
    void acceptsExactlyTenYears() throws Exception {
        mockMvc.perform(get("/api/transactions").param("from", "2016-01-01").param("to", "2025-12-31"))
                .andExpect(status().isOk());
    }

    @Test
    void rejectsMoreThanTenYears() throws Exception {
        postTransaction("""
                {"amount": -5, "description": "Alt", "date": "2016-01-01", "categoryId": %d}
                """.formatted(categoryId("Freizeit"))).andExpect(status().isCreated());

        mockMvc.perform(get("/api/transactions").param("from", "2016-01-01").param("to", "2026-01-01"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("to"))
                .andExpect(jsonPath("$.errors[0].message").value("Der Zeitraum darf höchstens 10 Jahre lang sein."));
    }

    // Ticket #102: nothing lies before the first booking, so the period starts there before the limit is checked
    @Test
    void startsAPeriodAtTheFirstBookingBeforeCheckingTheLimit() throws Exception {
        postTransaction("""
                {"amount": -5, "description": "Erste", "date": "2025-03-01", "categoryId": %d}
                """.formatted(categoryId("Freizeit"))).andExpect(status().isCreated());

        mockMvc.perform(get("/api/transactions").param("from", "2000-01-01").param("to", "2026-11-30"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].description", contains("Erste")));
    }

    @Test
    void listsNothingForALongPeriodWithoutBookings() throws Exception {
        mockMvc.perform(get("/api/transactions").param("from", "2000-01-01").param("to", "2026-11-30"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    void rejectsFromAfterTo() throws Exception {
        mockMvc.perform(get("/api/transactions").param("from", "2026-10-11").param("to", "2026-10-10"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("to"))
                .andExpect(jsonPath("$.errors[0].message").value("„Bis“ darf nicht vor „Von“ liegen."));
    }

    @ParameterizedTest
    @ValueSource(strings = {"from", "to"})
    void rejectsAPeriodWithOnlyOneDay(String given) throws Exception {
        String missing = given.equals("from") ? "to" : "from";
        mockMvc.perform(get("/api/transactions").param(given, "2026-10-10"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Der Parameter '" + missing + "' fehlt."));
    }

    @ParameterizedTest
    @ValueSource(strings = {"2026-10", "2026-02-30", "abc", "10.10.2026"})
    void rejectsInvalidDates(String date) throws Exception {
        mockMvc.perform(get("/api/transactions").param("from", date).param("to", "2026-12-31"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Ungültige Anfrage"));
    }

    @Test
    void rejectsMonthTogetherWithAPeriod() throws Exception {
        mockMvc.perform(get("/api/transactions")
                        .param("month", "2026-10").param("from", "2026-10-01").param("to", "2026-10-31"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Entweder 'month' oder 'from' und 'to' angeben."));
    }

    // R15: the period only shows the own entries
    @Test
    void listsOnlyTheOwnTransactionsOfThePeriod() throws Exception {
        create(body("-1", "Meins", "2026-10-10", categoryId("Freizeit")));
        User other = TestUsers.create(userService, "person-c@example.test");
        MockMvc otherMvc = TestUsers.mockMvcFor(context, other);

        otherMvc.perform(get("/api/transactions").param("from", "2026-01-01").param("to", "2026-12-31"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(0)));
    }

    // --- PUT /api/transactions/{id} (US4) ---

    @Test
    void updatesTransactionIncludingCategory() throws Exception {
        long id = create(body("10", "Alt", "2026-10-05", categoryId("Freizeit")));
        long salaryId = categoryId("Gehalt/Lohn (netto)");

        putTransaction(id, body("2000", "Neu", "2026-10-28", salaryId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(id))
                .andExpect(jsonPath("$.amount").value(2000.00))
                .andExpect(jsonPath("$.description").value("Neu"))
                .andExpect(jsonPath("$.date").value("2026-10-28"))
                .andExpect(jsonPath("$.categoryName").value("Gehalt/Lohn (netto)"));

        mockMvc.perform(get("/api/transactions").param("month", "2026-10"))
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].description").value("Neu"));
    }

    @Test
    void updateOfUnknownTransactionReturns404() throws Exception {
        putTransaction(999_999, body("10", "Test", "2026-10-05", categoryId("Freizeit")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("Nicht gefunden"));
    }

    @Test
    void updateWithInvalidBodyReturns400() throws Exception {
        long id = create(body("10", "Test", "2026-10-05", categoryId("Freizeit")));

        putTransaction(id, body("0", "Test", "2026-10-05", categoryId("Freizeit")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("amount"));
    }

    // --- POST /api/transactions/categorize (ticket #136) ---

    @Test
    void categorizesSeveralBookingsAtOnce() throws Exception {
        long first = create(body("-10", "Kino", "2026-10-05", categoryId("Freizeit")));
        long second = create(body("-20", "Bahn", "2026-10-06", categoryId("Freizeit")));
        long other = create(body("-30", "Bleibt", "2026-10-07", categoryId("Freizeit")));
        long mobility = categoryId("Mobilität");

        categorize("[%d, %d]".formatted(first, second), mobility)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[0].categoryName").value("Mobilität"));

        mockMvc.perform(get("/api/transactions").param("month", "2026-10"))
                .andExpect(jsonPath("$[?(@.id == %d)].categoryName".formatted(first)).value(contains("Mobilität")))
                .andExpect(jsonPath("$[?(@.id == %d)].categoryName".formatted(second)).value(contains("Mobilität")))
                .andExpect(jsonPath("$[?(@.id == %d)].categoryName".formatted(other)).value(contains("Freizeit")));
    }

    // R27: a transfer has no category; the selection never offers it
    @Test
    void categorizeRejectsATransferAndChangesNothing() throws Exception {
        long booking = create(body("-10", "Kino", "2026-10-05", categoryId("Freizeit")));
        String json = postTransaction("""
                {"amount": -500, "description": "Aufs Tagesgeld", "date": "2026-10-02", "transfer": true}""")
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        long transfer = ((Number) JsonPath.read(json, "$.id")).longValue();

        categorize("[%d, %d]".formatted(booking, transfer), categoryId("Mobilität"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("ids"));

        mockMvc.perform(get("/api/transactions").param("month", "2026-10"))
                .andExpect(jsonPath("$[?(@.id == %d)].categoryName".formatted(booking)).value(contains("Freizeit")));
    }

    // Ticket #238: one booking by id, e.g. the counterpart opened from the dialog; another user's is 404 (R15)
    @Test
    void returnsOneBookingAndHidesAnotherUsersBooking() throws Exception {
        long id = create(body("-12", "Kino", "2026-10-05", categoryId("Freizeit")));
        mockMvc.perform(get("/api/transactions/{id}", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.description").value("Kino"))
                .andExpect(jsonPath("$.counterpart").isEmpty());

        User other = TestUsers.create(userService, "person-c@example.test");
        TestUsers.mockMvcFor(context, other).perform(get("/api/transactions/{id}", id))
                .andExpect(status().isNotFound());
    }

    // R15: another user's booking in the body is 400
    @Test
    void categorizeRejectsAnotherUsersBooking() throws Exception {
        User other = TestUsers.create(userService, "person-c@example.test");
        MockMvc otherMvc = TestUsers.mockMvcFor(context, other);
        long otherCategory = categoryRepository.findAllByOwner(other).getFirst().getId();
        String json = otherMvc.perform(post("/api/transactions")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("-10", "Fremd", "2026-10-05", otherCategory)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        long foreign = ((Number) JsonPath.read(json, "$.id")).longValue();

        categorize("[%d]".formatted(foreign), categoryId("Mobilität"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("ids"));
    }

    @Test
    void categorizeNeedsBookingsAndACategory() throws Exception {
        long booking = create(body("-10", "Kino", "2026-10-05", categoryId("Freizeit")));

        categorize("[]", categoryId("Mobilität"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("ids"));
        mockMvc.perform(post("/api/transactions/categorize")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ids\": [%d]}".formatted(booking)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("categoryId"));
        categorize("[%d]".formatted(booking), 999_999)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("categoryId"));
    }

    // --- DELETE /api/transactions/{id} (US4) ---

    @Test
    void deletesTransaction() throws Exception {
        long id = create(body("10", "Test", "2026-10-05", categoryId("Freizeit")));

        mockMvc.perform(delete("/api/transactions/{id}", id))
                .andExpect(status().isNoContent());
        mockMvc.perform(get("/api/transactions").param("month", "2026-10"))
                .andExpect(jsonPath("$", hasSize(0)));
        mockMvc.perform(delete("/api/transactions/{id}", id))
                .andExpect(status().isNotFound());
    }

    // --- helpers ---

    private static String body(String amount, String description, String date, long categoryId) {
        return """
                {"amount": %s, "description": "%s", "date": "%s", "categoryId": %d}
                """.formatted(amount, description, date, categoryId);
    }

    private long create(String body) throws Exception {
        String json = postTransaction(body)
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(json, "$.id")).longValue();
    }

    private ResultActions postTransaction(String body) throws Exception {
        return mockMvc.perform(post("/api/transactions")
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    private ResultActions categorize(String ids, long categoryId) throws Exception {
        return mockMvc.perform(post("/api/transactions/categorize")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"ids\": %s, \"categoryId\": %d}".formatted(ids, categoryId)));
    }

    private ResultActions putTransaction(long id, String body) throws Exception {
        return mockMvc.perform(put("/api/transactions/{id}", id)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    private long categoryId(String name) {
        return categoryRepository.findAllByOwner(user).stream()
                .filter(c -> c.getName().equals(name))
                .findFirst().orElseThrow()
                .getId();
    }
}
