package io.github.mirco104.budget.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import io.github.mirco104.budget.TestUsers;
import io.github.mirco104.budget.bankaccount.AccountRole;
import io.github.mirco104.budget.bankaccount.Bank;
import io.github.mirco104.budget.bankaccount.BankAccount;
import io.github.mirco104.budget.bankaccount.BankAccountSource;
import io.github.mirco104.budget.bankaccount.BankStatement;
import io.github.mirco104.budget.category.Category;
import io.github.mirco104.budget.closing.ClosedMonth;
import io.github.mirco104.budget.device.DeviceToken;
import io.github.mirco104.budget.goal.SavingGoal;
import io.github.mirco104.budget.importer.BankProfile;
import io.github.mirco104.budget.importer.ImportBatch;
import io.github.mirco104.budget.invitation.Invitation;
import io.github.mirco104.budget.notification.DismissedNotification;
import io.github.mirco104.budget.passkey.Passkey;
import io.github.mirco104.budget.passwordreset.PasswordReset;
import io.github.mirco104.budget.plan.EntryMode;
import io.github.mirco104.budget.plan.ItemTerm;
import io.github.mirco104.budget.plan.PlannedItem;
import io.github.mirco104.budget.plan.RhythmUnit;
import io.github.mirco104.budget.pot.PotAdjustment;
import io.github.mirco104.budget.transaction.Transaction;
import io.github.mirco104.budget.user.Role;
import io.github.mirco104.budget.user.User;
import io.github.mirco104.budget.user.UserService;
import io.github.mirco104.budget.wealth.Asset;
import io.github.mirco104.budget.wealth.AssetClass;
import io.github.mirco104.budget.wealth.AssetPrice;
import io.github.mirco104.budget.wealth.DepotValue;
import io.github.mirco104.budget.wealth.ExemptionOrder;
import io.github.mirco104.budget.wealth.Holdings.TradeKind;
import io.github.mirco104.budget.wealth.PriceMode;
import io.github.mirco104.budget.wealth.SavingsPlan;
import io.github.mirco104.budget.wealth.SavingsPlanRun;
import io.github.mirco104.budget.wealth.SavingsPlanSplit;
import io.github.mirco104.budget.wealth.SecurityTrade;
import io.github.mirco104.budget.wealth.SriSource;
import io.github.mirco104.budget.wealth.TaxAllowance;
import io.github.mirco104.budget.wealth.WealthItem;
import io.github.mirco104.budget.wealth.WealthItemClass;
import io.github.mirco104.budget.wealth.WealthItemKind;
import io.github.mirco104.budget.wealth.WealthValue;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

/**
 * US16, decision 230: the export has the data of every table and deleting the account leaves none. A new table fails
 * here until it is listed below: with its place in the export, or with the reason why it is not in it.
 */
@SpringBootTest
@Transactional
class ExportAndDeleteTest {

    /** Table to the place of its rows in the export. */
    private static final Map<String, String> EXPORTED = new TreeMap<>(Map.ofEntries(
            Map.entry("account_balances", "$.bankAccounts[*].balances[*]"),
            Map.entry("asset_prices", "$.wealth.assets[*].prices[*]"),
            Map.entry("assets", "$.wealth.assets[*]"),
            Map.entry("bank_account_sources", "$.bankAccounts[*].sources[*]"),
            Map.entry("bank_accounts", "$.bankAccounts[*]"),
            Map.entry("banks", "$.banks[*]"),
            Map.entry("category", "$.categories[*]"),
            Map.entry("depot_values", "$.wealth.depotValues[*]"),
            Map.entry("device_tokens", "$.devices[*]"),
            Map.entry("dismissed_notifications", "$.dismissedNotifications[*]"),
            Map.entry("exemption_orders", "$.wealth.exemptionOrders[*]"),
            Map.entry("import_batches", "$.imports[*]"),
            Map.entry("invitations", "$.invitations[*]"),
            Map.entry("item_terms", "$.plannedItems[*].terms[*]"),
            Map.entry("month_closings", "$.monthClosings[*]"),
            Map.entry("passkeys", "$.passkeys[*]"),
            Map.entry("planned_items", "$.plannedItems[*]"),
            Map.entry("pot_adjustments", "$.savingGoals[*].adjustments[*]"),
            Map.entry("saving_goals", "$.savingGoals[*]"),
            Map.entry("savings_plan_runs", "$.wealth.savingsPlanRuns[*]"),
            Map.entry("savings_plan_splits", "$.wealth.savingsPlanSplits[*]"),
            Map.entry("security_trades", "$.wealth.trades[*]"),
            Map.entry("tax_allowances", "$.wealth.taxAllowances[*]"),
            Map.entry("transactions", "$.transactions[*]"),
            Map.entry("wealth_items", "$.wealth.items[*]"),
            Map.entry("wealth_values", "$.wealth.items[*].values[*]")));

    /** Tables of a user that are not exported: a link for a new password is a secret of a few days. */
    private static final Set<String> SECRET = Set.of("password_resets");

    /** Tables without data of a user. */
    private static final Set<String> SHARED = Set.of("flyway_schema_history", "quote_histories", "quotes", "users");

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private UserService userService;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private JdbcTemplate jdbc;

    private User user;
    private MockMvc mockMvc;

    @BeforeEach
    void createARowInEveryTable() {
        user = entityManager.find(User.class, TestUsers.create(userService, "person-x@example.test", Role.ADMIN).getId());
        mockMvc = TestUsers.mockMvcFor(context, user);
        LocalDate day = LocalDate.of(2026, 10, 5);
        Instant now = Instant.parse("2026-10-05T10:00:00Z");

        Bank bank = save(new Bank(user, "Beispielbank", 0));
        BankAccount giro = entityManager.createQuery("select a from BankAccount a where a.owner = :owner",
                BankAccount.class).setParameter("owner", user).getSingleResult();
        giro.setBank(bank);
        BankAccount depot = new BankAccount(user, "Depot", null, false);
        depot.setRole(AccountRole.DEPOT);
        save(depot);
        save(new BankAccountSource(user, giro, "SOURCE"));
        BankStatement balance = new BankStatement(user, giro, day);
        balance.enter(new BigDecimal("1500.00"), 0);
        save(balance);
        SavingGoal goal = new SavingGoal(user);
        goal.update("Urlaub", new BigDecimal("900.00"), null);
        goal.setAccount(giro);
        save(goal);
        save(new PotAdjustment(user, goal, day, PotAdjustment.Kind.OPENING, new BigDecimal("77.00")));
        save(new ClosedMonth(user, day.withDayOfMonth(1), new BigDecimal("12.00"), goal));
        ImportBatch batch = save(new ImportBatch(user, BankProfile.values()[0], now, day, day, 1));

        UUID key = UUID.randomUUID();
        PlannedItem item = new PlannedItem(user, key, day);
        item.update("Sparplan", new BigDecimal("-50.00"), true, null, giro, RhythmUnit.MONTH, 1, day, EntryMode.MANUAL,
                false, YearMonth.from(day));
        item.setTargetAccount(depot);
        save(item);

        Asset asset = new Asset(user, null, "TEST");
        asset.update("Beispiel-ETF", AssetClass.ETF, 4, 4, SriSource.KID, PriceMode.MANUAL);
        save(asset);
        // Both sides of a transfer, the counterpart of an import, and an income of an asset
        Transaction out = save(new Transaction(user, new BigDecimal("-50.00"), "Sparplan", day, null, giro, true));
        Transaction in = save(new Transaction(user, new BigDecimal("50.00"), "Sparplan", day, null, depot, true));
        out.setTransferPeer(in);
        in.setTransferPeer(out);
        Transaction left = save(new Transaction(user, new BigDecimal("-9.00"), "Umbuchung", day, null, giro, true));
        Transaction right = save(new Transaction(user, new BigDecimal("9.00"), "Umbuchung", day, null, depot, true));
        left.setTransferCounterpart(right);
        right.setTransferCounterpart(left);
        right.markImported(batch, "print", "Person B", null);
        Transaction income = new Transaction(user, new BigDecimal("3.21"), "Dividende", day, null, depot, false);
        income.setAsset(asset, null);
        save(income);
        ItemTerm term = new ItemTerm(user, key, day);
        term.link(out);
        save(term);

        save(new AssetPrice(user, asset, day, new BigDecimal("101.5")));
        save(new SavingsPlanSplit(user, key, day.withDayOfMonth(1), asset, new BigDecimal("50.00")));
        SavingsPlanRun run = save(new SavingsPlanRun(user, key, day, SavingsPlan.RunState.DONE));
        SecurityTrade trade = new SecurityTrade(user, asset, depot, day, TradeKind.BUY, new BigDecimal("0.5"),
                new BigDecimal("100"), null);
        trade.setTransaction(out, false);
        trade.setSavingsPlanRun(run);
        save(trade);
        DepotValue value = new DepotValue(user, depot, day);
        value.set(new BigDecimal("52.00"), false, 0);
        save(value);
        ExemptionOrder order = new ExemptionOrder(user, 2026, bank);
        order.update(new BigDecimal("500.00"), new BigDecimal("4.00"), day);
        save(order);
        save(new TaxAllowance(user, 2026, new BigDecimal("1000.00")));
        WealthItem flat = new WealthItem(user, WealthItemKind.values()[0]);
        flat.update("Wohnung", WealthItemClass.values()[0], null);
        save(flat);
        save(new WealthValue(user, flat, day, new BigDecimal("200000.00")));
        WealthItem debt = new WealthItem(user, WealthItemKind.DEBT);
        debt.update("Kredit", WealthItemClass.LOAN, flat);
        save(debt);

        save(new DeviceToken(user, "selector", "secret-hash", "Firefox", now));
        save(new Passkey(user, "credential", "public-key", "attestation", 0, true, false, false, "", "Handy", now));
        save(new Invitation("invitation-token", user, now));
        save(new PasswordReset("reset-hash", user, user, now));
        save(new DismissedNotification(user, "KEY", "VALUE"));
        Category child = new Category(user, "Kinder-Test", 99, "other");
        child.moveTo(entityManager.createQuery("select c from Category c where c.owner = :owner and c.parent is null",
                Category.class).setParameter("owner", user).setMaxResults(1).getSingleResult());
        save(child);
        entityManager.flush();
        entityManager.clear();
    }

    /** scripts/test-copy.sh stops at a table without owner_id that its filter does not name. */
    @Test
    void theFilterOfTheTestEnvironmentKnowsEveryTableWithoutOwner() throws java.io.IOException {
        String filter = java.nio.file.Files.readString(java.nio.file.Path.of("../scripts/test-env/filter-accounts.sql"));
        List<String> withoutOwner = jdbc.queryForList("""
                select lower(t.table_name) from information_schema.tables t
                where lower(t.table_schema) = 'public' and t.table_type = 'BASE TABLE' and not exists (
                    select 1 from information_schema.columns c where c.table_schema = t.table_schema
                    and c.table_name = t.table_name and lower(c.column_name) = 'owner_id')""", String.class);

        assertThat(withoutOwner).contains("quotes", "users")
                .allSatisfy(table -> assertThat(filter).contains("'" + table + "'"));
    }

    @Test
    void everyTableIsListedHere() {
        Set<String> listed = new TreeSet<>(EXPORTED.keySet());
        listed.addAll(SECRET);
        listed.addAll(SHARED);
        assertThat(jdbc.queryForList("""
                select lower(table_name) from information_schema.tables where lower(table_schema) = 'public'
                """, String.class)).containsExactlyInAnyOrderElementsOf(listed);
    }

    @Test
    void theExportHasTheRowsOfEveryTable() throws Exception {
        String json = mockMvc.perform(get("/api/account/export")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        EXPORTED.forEach((table, path) -> assertThat((List<?>) JsonPath.read(json, path)).as(table)
                .hasSize(rows(table)).isNotEmpty());
        assertThat((List<String>) JsonPath.read(json, "$.transactions[?(@.description == 'Dividende')].asset"))
                .containsExactly("Beispiel-ETF");
        assertThat((List<String>) JsonPath.read(json, "$.bankAccounts[?(@.name == 'Depot')].role")).containsExactly("DEPOT");
        assertThat((List<String>) JsonPath.read(json, "$.wealth.items[?(@.name == 'Kredit')].linkedItem"))
                .containsExactly("Wohnung");
        // Nothing that signs in
        assertThat(json).doesNotContain("secret-hash", "selector", "public-key", "credential", "attestation",
                "invitation-token", "reset-hash", user.getPasswordHash());
    }

    @Test
    void deletingTheAccountLeavesNoRow() throws Exception {
        mockMvc.perform(delete("/api/account").contentType(MediaType.APPLICATION_JSON)
                .content("{\"password\": \"%s\"}".formatted(TestUsers.PASSWORD))).andExpect(status().isNoContent());

        entityManager.flush();
        List<String> tables = new ArrayList<>(EXPORTED.keySet());
        tables.addAll(SECRET);
        assertThat(tables).allSatisfy(table -> assertThat(rows(table)).as(table).isZero());
        assertThat(jdbc.queryForObject("select count(*) from users where id = ?", Integer.class, user.getId())).isZero();
    }

    /** The rows of the user, by whichever columns point at users. */
    private int rows(String table) {
        List<String> columns = jdbc.queryForList("""
                select lower(column_name) from information_schema.columns
                where lower(table_schema) = 'public' and lower(table_name) = ?
                  and lower(column_name) in ('owner_id', 'user_id', 'created_by_id')
                """, String.class, table);
        assertThat(columns).as("owner of " + table).isNotEmpty();
        return jdbc.queryForObject("select count(*) from " + table + " where "
                + String.join(" or ", columns.stream().map(c -> c + " = " + user.getId()).toList()), Integer.class);
    }

    private <T> T save(T entity) {
        entityManager.persist(entity);
        return entity;
    }
}
