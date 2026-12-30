package io.github.mirco104.budget.pot;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import io.github.mirco104.budget.TestUsers;
import io.github.mirco104.budget.user.UserRepository;
import java.nio.charset.StandardCharsets;
import java.sql.Date;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.util.TestPropertyValues;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.context.WebApplicationContext;

/**
 * R97: the app starts on the data of version 49. It runs on H2 and, when the tests run on PostgreSQL (CI), there in a
 * schema of its own. All data is relative to today, because the stand is that of the day of the migration.
 */
@SpringBootTest
@ContextConfiguration(initializers = PotMigrationTest.Version49.class)
class PotMigrationTest {

    private static final LocalDate TODAY = LocalDate.now();
    private static final YearMonth MONTH = YearMonth.from(TODAY);
    private static final YearMonth LAST = MONTH.minusMonths(1);
    private static final YearMonth BEFORE = MONTH.minusMonths(2);
    private static final UUID HOLIDAY_RATE = UUID.randomUUID();
    private static final UUID OLD_RATE = UUID.randomUUID();
    private static final UUID CAR = UUID.randomUUID();
    private static final UUID TAX = UUID.randomUUID();
    private static final UUID GARAGE = UUID.randomUUID();
    private static final UUID RATE_B = UUID.randomUUID();
    private static Map<Long, String> balancesBefore;

    static class Version49 implements ApplicationContextInitializer<ConfigurableApplicationContext> {
        @Override
        public void initialize(ConfigurableApplicationContext context) {
            String url = context.getEnvironment().getRequiredProperty("spring.datasource.url");
            String user = context.getEnvironment().getProperty("spring.datasource.username");
            String password = context.getEnvironment().getProperty("spring.datasource.password");
            if (url.startsWith("jdbc:postgresql")) {
                JdbcTemplate jdbc = new JdbcTemplate(new DriverManagerDataSource(url, user, password));
                jdbc.execute("drop schema if exists pot_migration cascade");
                jdbc.execute("create schema pot_migration");
                url += (url.contains("?") ? "&" : "?") + "currentSchema=pot_migration";
            } else {
                url = "jdbc:h2:mem:pot-migration;DB_CLOSE_DELAY=-1;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH";
            }
            DriverManagerDataSource source = new DriverManagerDataSource(url, user, password);
            Flyway.configure().dataSource(source).target("49").load().migrate();
            JdbcTemplate jdbc = new JdbcTemplate(source);
            new Data(jdbc).insert();
            balancesBefore = balances(jdbc);
            TestPropertyValues.of("spring.datasource.url=" + url).applyTo(context);
        }
    }

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private JdbcTemplate jdbc;

    private MockMvc personA;
    private MockMvc personB;

    @BeforeEach
    void signIn() {
        personA = TestUsers.mockMvcFor(context, userRepository.findByEmail("person-a@example.test").orElseThrow());
        personB = TestUsers.mockMvcFor(context, userRepository.findByEmail("person-b@example.test").orElseThrow());
    }

    @Test
    void everyStandBalanceAndLeftoverStays() throws Exception {
        for (int run = 0; run < 2; run++) {
            String goals = read(personA, "/api/saving-goals");
            assertThat(JsonPath.<List<String>>read(goals, "$[*].name")).containsExactly("Alt", "Fahrrad", "Urlaub");
            // Alt was never taken over: its one Sparrate. Fahrrad: 200 + 40 − 120. Urlaub: 500 + 100 + 50 − 30 − 80
            assertThat(JsonPath.<List<Double>>read(goals, "$[*].reserved")).containsExactly(10.0, 120.0, 540.0);
            String choices = read(personA, "/api/pots/choices?date=" + TODAY);
            // Kfz: three rates of 50 − 60. Steuer: 70 + 20
            assertThat(JsonPath.<List<Double>>read(choices, "$.reserves[?(@.name == 'Kfz')].available")).containsExactly(90.0);
            assertThat(JsonPath.<List<Double>>read(choices, "$.reserves[?(@.name == 'Steuer')].available")).containsExactly(90.0);
            // 3,000 − 260 spent − 120 saved − 70 for the reserves + 260 paid by goals and the reserve
            assertThat(JsonPath.<Double>read(read(personA, "/api/month-closings/" + LAST), "$.leftover")).isEqualTo(2810.0);

        }
        assertThat(balances(jdbc)).isEqualTo(balancesBefore);
        assertThat(count("transactions t join transactions p on p.id = t.transfer_peer_id where t.account_id = p.account_id")).isZero();
        assertThat(count("transactions where auto = true")).isZero();
        // Kfz already had its stand, Alt nothing to remember; nothing is left to convert and a second run changes nothing
        assertThat(count("pot_adjustments a join users u on u.id = a.owner_id where u.display_name = 'Person A'")).isEqualTo(3);
        assertThat(count("pot_adjustments a join users u on u.id = a.owner_id where u.display_name = 'Person A' and a.amount is null"))
                .isZero();
    }

    @Test
    void theRealTransfersSayWhatTheyAreFor() throws Exception {
        read(personA, "/api/saving-goals");
        String bookings = read(personA, "/api/transactions?month=" + LAST);
        assertThat(JsonPath.<List<String>>read(bookings, "$[?(@.description == 'Zurück')].purpose.name")).containsOnly("Urlaub");
        assertThat(JsonPath.<List<String>>read(bookings, "$[?(@.description == 'Steuer')].purpose.name")).containsOnly("Steuer");
        assertThat(JsonPath.<List<String>>read(bookings, "$[?(@.description == 'Flug')].paidFrom.name")).containsExactly("Urlaub");
        assertThat(JsonPath.<List<Double>>read(bookings, "$[?(@.description == 'Flug')].paidFrom.amount")).containsExactly(80.0);
        // The money taken out of the goal still lowers Gespart: 100 + 50 − 30
        assertThat(JsonPath.<Double>read(read(personA, "/api/dashboard?month=" + LAST), "$.saving.actual")).isEqualTo(120.0);
    }

    // R98: also in stage 1; the Sparrate without a goal stays without one
    @Test
    void theOtherUserKeepsTheOwnGoal() throws Exception {
        for (int run = 0; run < 2; run++) {
            String goals = read(personB, "/api/saving-goals");
            assertThat(JsonPath.<List<String>>read(goals, "$[*].name")).containsExactly("Notgroschen");
            assertThat(JsonPath.<List<Double>>read(goals, "$[*].reserved")).containsExactly(300.0);
            assertThat(JsonPath.<List<String>>read(goals, "$[*].accountName")).containsOnlyNulls();
            assertThat(JsonPath.<Double>read(read(personB, "/api/plan?month=" + MONTH), "$.saving")).isEqualTo(50.0);
        }
    }

    // Decision 180: an expense that was only partly covered stays so, so the budget and Übrig of the past stay
    @Test
    void aPartlyCoveredPaymentStaysAsItWas() throws Exception {
        MockMvc personC = as("person-c@example.test");
        for (int run = 0; run < 2; run++) {
            String goals = read(personC, "/api/saving-goals");
            assertThat(JsonPath.<List<String>>read(goals, "$[*].name")).containsExactly("Früher", "Leer", "Reise", "Zelten");
            assertThat(JsonPath.<List<Double>>read(goals, "$[*].reserved")).containsExactly(130.0, 0.0, 0.0, 0.0);
            String choices = read(personC, "/api/pots/choices?date=" + TODAY);
            assertThat(JsonPath.<List<Double>>read(choices, "$.reserves[*].available")).containsExactly(20.0);

            String dashboard = read(personC, "/api/dashboard?month=" + LAST);
            // Trip 300 of 480, Zelt 50 of 80, Karte nothing of 30, Werkstatt 40 of 100, Früher all 70
            assertThat(JsonPath.<Double>read(dashboard, "$.expenses.actual")).isEqualTo(760.0);
            assertThat(JsonPath.<Double>read(dashboard, "$.expenses.fromSetAside")).isEqualTo(460.0);
            // 2,000 − 760 − 20 for the reserve + 460
            assertThat(JsonPath.<Double>read(read(personC, "/api/month-closings/" + LAST), "$.leftover")).isEqualTo(1680.0);
        }
    }

    // Section 31.3: also a goal that is only the name of its Sparrate stays; the user can delete it, the Sparrate goes on
    @Test
    void aGoalThatIsOnlyTheNameOfItsSparrateStays() throws Exception {
        MockMvc personF = as("person-f@example.test");
        for (int run = 0; run < 2; run++) {
            assertThat(JsonPath.<List<String>>read(read(personF, "/api/saving-goals"), "$[*].name")).containsExactly("Auto", "Rad", "Tagesgeld");
            String plan = read(personF, "/api/plan?month=" + MONTH.plusMonths(1));
            assertThat(JsonPath.<Double>read(plan, "$.saving")).isEqualTo(150.0);
            assertThat(JsonPath.<List<String>>read(plan, "$.items[?(@.name == 'tagesgeld ')].savingGoalName")).containsExactly("Tagesgeld");
            assertThat(JsonPath.<List<String>>read(plan, "$.items[?(@.name == 'Auto')].savingGoalName")).containsExactly("Auto");
            assertThat(JsonPath.<Double>read(read(personF, "/api/dashboard?month=" + LAST), "$.saving.actual")).isEqualTo(100.0);
        }
        String goals = read(personF, "/api/saving-goals");
        int id = JsonPath.<List<Integer>>read(goals, "$[?(@.name == 'Tagesgeld')].id").getFirst();
        personF.perform(delete("/api/saving-goals/{id}", id)).andExpect(status().isOk());
        assertThat(JsonPath.<List<String>>read(read(personF, "/api/saving-goals"), "$[*].name")).containsExactly("Auto", "Rad");
        String plan = read(personF, "/api/plan?month=" + MONTH.plusMonths(1));
        assertThat(JsonPath.<Double>read(plan, "$.saving")).isEqualTo(150.0);
        assertThat(JsonPath.<List<String>>read(plan, "$.items[?(@.name == 'tagesgeld')].savingGoalName")).containsOnlyNulls();
        assertThat(JsonPath.<Double>read(read(personF, "/api/dashboard?month=" + LAST), "$.saving.actual")).isEqualTo(100.0);
        // A month closed without a goal had no meaning any more
        assertThat(count("month_closings m join users u on u.id = m.owner_id where u.display_name = 'Person F'")).isZero();
    }

    // Decision 180: the pot on the savings account came after the payment, whose silent transfer came later still. The
    // overview of that month showed the calculation, not the pot, and keeps doing so
    @Test
    void aPaymentBeforeThePotKeepsItsCalculation() throws Exception {
        MockMvc personE = as("person-e@example.test");
        for (int run = 0; run < 2; run++) {
            // 60 and 1,000 went in and out again
            String choices = read(personE, "/api/pots/choices?date=" + TODAY);
            assertThat(JsonPath.<List<Double>>read(choices, "$.reserves[*].available")).containsExactly(0.0, 0.0);
            // Teils 600 every 6 months, from the fifth month before: 5 × 100. Vorab 1,200 a year: 3 × 100
            assertBudget(personE, LAST, 500.0, 200.0);
            assertBudget(personE, LAST.minusMonths(2), 300.0, 1000.0);
        }
    }

    private static void assertBudget(MockMvc user, YearMonth month, double fromReserves, double budget) throws Exception {
        String dashboard = read(user, "/api/dashboard?month=" + month);
        assertThat(JsonPath.<Double>read(dashboard, "$.expenses.fromSetAside")).isEqualTo(fromReserves);
        String category = month.equals(LAST) ? "Teils" : "Vorab";
        assertThat(JsonPath.<List<Double>>read(dashboard, "$.categories[?(@.name == '" + category + "')].actual"))
                .containsExactly(budget);
    }

    // Decision 181: the open tab of before the update may write first; the stand of before counts, not the one after it
    @Test
    void theTakeOverRunsBeforeTheFirstWrite() throws Exception {
        MockMvc personD = as("person-d@example.test");
        long goal = jdbc.queryForObject("select id from saving_goals where name = 'Urlaub D'", Long.class);
        long category = jdbc.queryForObject("select c.id from category c join users u on u.id = c.owner_id "
                + "where u.display_name = 'Person D'", Long.class);
        int status = personD.perform(post("/api/transactions").contentType(MediaType.APPLICATION_JSON).content("""
                {"amount": -50, "description": "Hotel", "date": "%s", "categoryId": %d, "savingGoalId": %d}"""
                .formatted(TODAY, category, goal))).andReturn().getResponse().getStatus();
        assertThat(status).isEqualTo(201);
        // 500 − 100 of before − 50
        assertThat(JsonPath.<List<Double>>read(read(personD, "/api/saving-goals"), "$[*].reserved")).containsExactly(350.0);
    }

    private MockMvc as(String email) {
        return TestUsers.mockMvcFor(context, userRepository.findByEmail(email).orElseThrow());
    }

    private int count(String from) {
        return jdbc.queryForObject("select count(*) from " + from, Integer.class);
    }

    private static Map<Long, String> balances(JdbcTemplate jdbc) {
        Map<Long, String> result = new TreeMap<>();
        jdbc.query("select account_id, sum(amount) as balance from transactions group by account_id",
                row -> {
                    result.put(row.getLong(1), row.getBigDecimal(2).setScale(2).toPlainString());
                });
        return result;
    }

    private static String read(MockMvc mockMvc, String url) throws Exception {
        var response = mockMvc.perform(get(url)).andReturn().getResponse();
        assertThat(response.getStatus()).as(url).isEqualTo(200);
        return response.getContentAsString(StandardCharsets.UTF_8);
    }

    /** What the app had booked for two users up to version 49. */
    private record Data(JdbcTemplate jdbc) {

        void insert() {
            long a = user("Person A", 4);
            long food = insert("insert into category (owner_id, name, sort_order) values (?, 'Alltag', 1)", a);
            long giro = account(a, "Girokonto", "EVERYDAY", true);
            long savings = account(a, "Tagesgeld", "SAVINGS", false);
            long holiday = goal(a, "Urlaub", savings);
            long bike = goal(a, "Fahrrad", giro);
            long old = goal(a, "Alt", null);
            for (String pot : List.of("*", "G:" + holiday, "G:" + bike, "R:" + TAX)) {
                jdbc.update("insert into pot_openings (owner_id, pot, opened_on) values (?, ?, ?)", a, pot, day(BEFORE, 1));
            }
            booking(a, giro, "Gehalt", "3000", LAST, food);

            // A goal with its opening, a Sparrate, two real transfers of the user and a payment booked three times (#326)
            pot(silent(a, savings, "Anfangsstand Urlaub", "500", BEFORE, false, true), "pot_to_goal_id", holiday);
            saving(a, HOLIDAY_RATE, "Urlaub", "100", giro, savings, holiday, LAST);
            long rate = transfer(a, giro, savings, "Urlaub", "100", LAST, true, false);
            pot(rate, "pot_to_goal_id", holiday);
            term(a, HOLIDAY_RATE, LAST, rate);
            pot(transfer(a, giro, savings, "Extra", "50", LAST, true, false), "pot_to_goal_id", holiday);
            pot(transfer(a, savings, giro, "Zurück", "30", LAST, true, false), "pot_from_goal_id", holiday);
            paid(a, giro, "Flug", "80", food, "saving_goal_id", holiday, "pot_from_goal_id", savings, 3);

            // A goal on the everyday account: a transfer of the user without account movement, a closed month, twice paid
            pot(silent(a, giro, "Fahrrad", "200", BEFORE, false, false), "pot_to_goal_id", bike);
            long leftover = silent(a, giro, "Übrig", "40", BEFORE, true, false);
            pot(leftover, "pot_to_goal_id", bike);
            jdbc.update("insert into month_closings (owner_id, closing_month, amount, saving_goal_id, transaction_id) "
                    + "values (?, ?, 40, ?, ?)", a, day(BEFORE, 1), bike, leftover);
            paid(a, giro, "Schloss", "120", food, "saving_goal_id", bike, "pot_from_goal_id", giro, 2);

            // A goal the take-over of section 27 never reached
            saving(a, OLD_RATE, "Alt", "10", giro, null, old, BEFORE);
            term(a, OLD_RATE, BEFORE, booking(a, giro, "Alt", "-10", BEFORE, null));

            // A reserve on the account of its item with a rate per month, and one on the savings account
            expense(a, CAR, "Kfz", "-600", food, giro, "IN_APP", null);
            for (YearMonth month : List.of(BEFORE, LAST, MONTH)) {
                long share = silent(a, giro, "Rücklage Kfz", "50", month, true, true);
                pot(share, "pot_to_item_key", CAR);
                jdbc.update("insert into reserve_rates (owner_id, item_key, rate_month, transaction_id) values (?, ?, ?, ?)",
                        a, CAR, day(month, 1), share);
            }
            paid(a, giro, "Kfz", "60", food, "reserve_item_key", CAR, "pot_from_item_key", giro, 2);
            expense(a, TAX, "Steuer", "-240", food, giro, "ACCOUNT", savings);
            pot(silent(a, savings, "Anfangsstand Rücklage Steuer", "70", BEFORE, false, true), "pot_to_item_key", TAX);
            pot(transfer(a, giro, savings, "Steuer", "20", LAST, true, false), "pot_to_item_key", TAX);

            partlyCovered();
            paidBeforeThePot();
            onlyTheNameOfTheRate();
            long d = user("Person D", 4);
            long giroD = account(d, "Girokonto D", "EVERYDAY", true);
            long foodD = insert("insert into category (owner_id, name, sort_order) values (?, 'Alltag', 1)", d);
            long goalD = opened(d, "Urlaub D", giroD, "500");
            paid(d, giroD, "Flug", "100", foodD, "saving_goal_id", goalD, "pot_from_goal_id", giroD, 1);

            long b = user("Person B", 1);
            long giroB = account(b, "Girokonto B", "EVERYDAY", true);
            long savingsB = account(b, "Tagesgeld B", "SAVINGS", false);
            long foodB = insert("insert into category (owner_id, name, sort_order) values (?, 'Alltag', 1)", b);
            long goalB = goal(b, "Notgroschen", null);
            jdbc.update("insert into pot_openings (owner_id, pot, opened_on) values (?, ?, ?)", b, "G:" + goalB, day(BEFORE, 1));
            pot(silent(b, giroB, "Anfangsstand Notgroschen", "300", BEFORE, false, true), "pot_to_goal_id", goalB);
            saving(b, RATE_B, "Sparen B", "50", giroB, savingsB, null, LAST);
            term(b, RATE_B, LAST, transfer(b, giroB, savingsB, "Sparen B", "50", LAST, true, false));
            booking(b, savingsB, "Einkauf", "-20", LAST, foodB);
        }

        private void partlyCovered() {
            long c = user("Person C", 4);
            long giro = account(c, "Girokonto C", "EVERYDAY", true);
            long food = insert("insert into category (owner_id, name, sort_order) values (?, 'Alltag', 1)", c);
            booking(c, giro, "Gehalt", "2000", LAST,
                    insert("insert into category (owner_id, name, sort_order) values (?, 'Gehalt', 2)", c));
            // Paid before the goal was taken over by section 27: all of it from the goal
            long earlier = goal(c, "Früher", giro);
            long expense = booking(c, giro, "Regal", "-70", LAST, food);
            pot(expense, "saving_goal_id", earlier);
            pot(silent(c, giro, "Anfangsstand Früher", "130", BEFORE, false, true), "pot_to_goal_id", earlier);
            jdbc.update("insert into pot_openings (owner_id, pot, opened_on, last_transaction_id) values (?, ?, ?, ?)", c,
                    "G:" + earlier, day(LAST, 2), expense);
            partly(c, giro, "Trip", "480", food, "saving_goal_id", opened(c, "Reise", giro, "300"), "pot_from_goal_id", "300");
            partly(c, giro, "Zelt", "80", food, "saving_goal_id", opened(c, "Zelten", giro, "50"), "pot_from_goal_id", "50");
            partly(c, giro, "Karte", "30", food, "saving_goal_id", opened(c, "Leer", giro, null), "pot_from_goal_id", null);
            expense(c, GARAGE, "Werkstatt", "-240", food, giro, "IN_APP", null);
            for (YearMonth month : List.of(BEFORE, LAST, MONTH)) {
                long share = silent(c, giro, "Rücklage Werkstatt", "20", month, true, true);
                pot(share, "pot_to_item_key", GARAGE);
                jdbc.update("insert into reserve_rates (owner_id, item_key, rate_month, transaction_id) values (?, ?, ?, ?)",
                        c, GARAGE, day(month, 1), share);
            }
            partly(c, giro, "Werkstatt", "100", food, "reserve_item_key", GARAGE, "pot_from_item_key", "40");
        }

        private void onlyTheNameOfTheRate() {
            long f = user("Person F", 4);
            long giro = account(f, "Girokonto F", "EVERYDAY", true);
            long savings = account(f, "Tagesgeld F", "SAVINGS", false);
            long name = goal(f, "Tagesgeld", savings);
            long hand = goal(f, "Rad", savings);
            jdbc.update("update saving_goals set target_amount = null where id in (?, ?)", name, hand);
            UUID rate = UUID.randomUUID();
            saving(f, rate, "tagesgeld ", "100", giro, savings, name, LAST);
            term(f, rate, LAST, transfer(f, giro, savings, "Tagesgeld", "100", LAST, true, false));
            // One with a target next to it
            saving(f, UUID.randomUUID(), "Auto", "50", giro, savings, goal(f, "Auto", savings), MONTH);
            jdbc.update("insert into month_closings (owner_id, closing_month, amount) values (?, ?, 40)", f, day(BEFORE, 1));
        }

        private void paidBeforeThePot() {
            long e = user("Person E", 4);
            long giro = account(e, "Girokonto E", "EVERYDAY", true);
            long savings = account(e, "Tagesgeld E", "SAVINGS", false);
            early(e, giro, savings, "Teils", "600", 6, LAST, "60");
            early(e, giro, savings, "Vorab", "1200", 12, LAST.minusMonths(2), "1000");
        }

        private void early(long owner, long giro, long savings, String name, String amount, int months, YearMonth due,
                String inPot) {
            long category = insert("insert into category (owner_id, name, sort_order) values (?, ?, 1)", owner, name);
            UUID key = UUID.randomUUID();
            jdbc.update("insert into planned_items (owner_id, item_key, name, amount, category_id, account_id, rhythm_unit, "
                    + "rhythm_count, anchor_date, entry_mode, valid_from, auto_from, reserve_mode, reserve_account_id) "
                    + "values (?, ?, ?, ?, ?, ?, 'MONTH', ?, ?, 'MANUAL', ?, ?, 'ACCOUNT', ?)", owner, key, name,
                    new java.math.BigDecimal(amount).negate(), category, giro, months, day(due, 1),
                    day(LAST.minusMonths(4), 1), day(LAST.minusMonths(4), 1), savings);
            jdbc.update("insert into pot_openings (owner_id, pot, opened_on) values (?, ?, ?)", owner, "R:" + key, day(MONTH, 1));
            pot(transfer(owner, giro, savings, name, inPot, due.minusMonths(1), true, false), "pot_to_item_key", key);
            long expense = booking(owner, giro, name, "-" + amount, due, category);
            pot(expense, "reserve_item_key", key);
            long silent = silent(owner, savings, "Aus " + name, inPot, due, true, true);
            pot(silent, "pot_from_item_key", key);
            pot(silent, "pot_source_id", expense);
        }

        private long opened(long owner, String name, long account, String opening) {
            long goal = goal(owner, name, account);
            jdbc.update("insert into pot_openings (owner_id, pot, opened_on) values (?, ?, ?)", owner, "G:" + goal, day(BEFORE, 1));
            if (opening != null) {
                pot(silent(owner, account, "Anfangsstand " + name, opening, BEFORE, false, true), "pot_to_goal_id", goal);
            }
            return goal;
        }

        private void partly(long owner, long account, String text, String amount, long category, String column, Object pot,
                String from, String covered) {
            long expense = booking(owner, account, text, "-" + amount, LAST, category);
            pot(expense, column, pot);
            if (covered != null) {
                long silent = silent(owner, account, "Aus " + text, covered, LAST, true, true);
                pot(silent, from, pot);
                pot(silent, "pot_source_id", expense);
            }
        }

        private static Date day(YearMonth month, int day) {
            return Date.valueOf(month.atDay(day));
        }

        private long insert(String sql, Object... values) {
            jdbc.update(sql, values);
            String table = sql.split(" ")[2];
            return jdbc.queryForObject("select max(id) from " + table, Long.class);
        }

        private long user(String name, int stage) {
            return insert("insert into users (email, password_hash, display_name, role, created_at, ist_stage, setup_done) "
                    + "values (?, 'x', ?, 'USER', current_timestamp, ?, true)",
                    name.toLowerCase().replace(' ', '-') + "@example.test", name, stage);
        }

        private long account(long owner, String name, String role, boolean standard) {
            return insert("insert into bank_accounts (owner_id, name, role, default_account) values (?, ?, ?, ?)",
                    owner, name, role, standard);
        }

        private long goal(long owner, String name, Long account) {
            return insert("insert into saving_goals (owner_id, name, target_amount, account_id) values (?, ?, 1000, ?)",
                    owner, name, account);
        }

        private long booking(long owner, long account, String text, String amount, YearMonth month, Long category) {
            boolean saving = category == null;
            return insert("insert into transactions (owner_id, account_id, description, amount, booking_date, category_id, "
                    + "transfer, saving) values (?, ?, ?, ?, ?, ?, ?, ?)", owner, account, text,
                    new java.math.BigDecimal(amount), day(month, 1), category, saving, saving);
        }

        /** Both sides; returns the outflow, which carries the pots (R48). */
        private long transfer(long owner, long from, long to, String text, String amount, YearMonth month, boolean saving,
                boolean auto) {
            long[] sides = new long[2];
            for (int i = 0; i < 2; i++) {
                sides[i] = insert("insert into transactions (owner_id, account_id, description, amount, booking_date, transfer, "
                        + "saving, auto) values (?, ?, ?, ?, ?, true, ?, ?)", owner, i == 0 ? from : to, text,
                        new java.math.BigDecimal(i == 0 ? "-" + amount : amount), day(month, 1), saving, auto);
            }
            jdbc.update("update transactions set transfer_peer_id = ? where id = ?", sides[1], sides[0]);
            jdbc.update("update transactions set transfer_peer_id = ? where id = ?", sides[0], sides[1]);
            return sides[0];
        }

        private long silent(long owner, long account, String text, String amount, YearMonth month, boolean saving, boolean auto) {
            return transfer(owner, account, account, text, amount, month, saving, auto);
        }

        private void pot(long transaction, String column, Object pot) {
            jdbc.update("update transactions set " + column + " = ? where id = ?", pot, transaction);
        }

        private void paid(long owner, long account, String text, String amount, long category, String column, Object pot,
                String from, long potAccount, int times) {
            long expense = booking(owner, account, text, "-" + amount, LAST, category);
            pot(expense, column, pot);
            for (int i = 0; i < times; i++) {
                long silent = silent(owner, potAccount, "Aus " + text, amount, LAST, from.equals("pot_from_item_key"), true);
                pot(silent, from, pot);
                pot(silent, "pot_source_id", expense);
            }
        }

        private void saving(long owner, UUID key, String name, String amount, long account, Long target, Long goal,
                YearMonth from) {
            jdbc.update("insert into planned_items (owner_id, item_key, name, amount, saving, account_id, depot_account_id, "
                    + "saving_goal_id, rhythm_unit, rhythm_count, anchor_date, entry_mode, valid_from, auto_from) "
                    + "values (?, ?, ?, ?, true, ?, ?, ?, 'MONTH', 1, ?, 'MANUAL', ?, ?)", owner, key, name,
                    new java.math.BigDecimal(amount).negate(), account, target, goal, day(from, 1), day(from, 1), day(from, 1));
        }

        private void expense(long owner, UUID key, String name, String amount, long category, long account, String mode,
                Long reserveAccount) {
            jdbc.update("insert into planned_items (owner_id, item_key, name, amount, category_id, account_id, rhythm_unit, "
                    + "rhythm_count, anchor_date, entry_mode, valid_from, auto_from, reserve_mode, reserve_account_id) "
                    + "values (?, ?, ?, ?, ?, ?, 'MONTH', 12, ?, 'MANUAL', ?, ?, ?, ?)", owner, key, name,
                    new java.math.BigDecimal(amount), category, account, day(MONTH.plusMonths(6), 1), day(BEFORE, 1),
                    day(BEFORE, 1), mode, reserveAccount);
        }

        private void term(long owner, UUID key, YearMonth month, long transaction) {
            jdbc.update("insert into item_terms (owner_id, item_key, term_date, transaction_id) "
                    + "values (?, ?, ?, ?)", owner, key, day(month, 1), transaction);
        }
    }
}
