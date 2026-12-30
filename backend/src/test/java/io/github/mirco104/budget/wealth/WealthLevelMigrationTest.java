package io.github.mirco104.budget.wealth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

/** Section 29.4: version 46 renames OPENING to HOLDING and gives users with a buy or sale the precision TRADES. */
class WealthLevelMigrationTest {

    // H2 binds check constraints to the session that created them, so Flyway and the test share one connection
    private final SingleConnectionDataSource dataSource = new SingleConnectionDataSource(
            "jdbc:h2:mem:wealth-level-migration;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH",
            "sa", "", true);

    @AfterEach
    void closeDatabase() {
        dataSource.destroy();
    }

    @Test
    void existingTradesDecideThePrecision() {
        Flyway.configure().dataSource(dataSource).target("45").load().migrate();
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        jdbc.update("""
                insert into users (email, password_hash, display_name, role, created_at) values
                    ('person-a@example.test', 'x', 'Person A', 'USER', current_timestamp),
                    ('person-b@example.test', 'x', 'Person B', 'USER', current_timestamp),
                    ('person-c@example.test', 'x', 'Person C', 'USER', current_timestamp)""");
        jdbc.update("insert into bank_accounts (owner_id, name, default_account, role) select id, 'Depot', false, 'DEPOT' from users");
        jdbc.update("""
                insert into assets (owner_id, name, isin, asset_class, sri, sri_source, price_mode)
                select id, 'Welt-ETF', 'IE00B4L5Y983', 'ETF', 4, 'KID', 'MANUAL' from users""");
        // A has a holding and a buy, B only a holding, C nothing
        jdbc.update("""
                insert into security_trades (owner_id, asset_id, depot_account_id, trade_date, kind, units, price, amount)
                select u.id, a.id, b.id, date '2026-12-01', k.kind, 10, 100, 1000
                from users u join assets a on a.owner_id = u.id join bank_accounts b on b.owner_id = u.id,
                    (values ('OPENING'), ('BUY')) as k(kind)
                where u.display_name = 'Person A' or (u.display_name = 'Person B' and k.kind = 'OPENING')""");

        jdbc.update("insert into savings_plan_runs (owner_id, item_key, run_month, state) "
                + "select id, '7d9f0f0e-0000-4000-8000-000000000001', date '2026-11-01', 'DONE' from users where display_name = 'Person A'");

        Flyway.configure().dataSource(dataSource).load().migrate();

        assertThat(jdbc.queryForList("select display_name || ':' || wealth_level || ':' || wealth_setup_done from users order by id",
                String.class)).map(s -> s.toLowerCase(java.util.Locale.ROOT))
                .containsExactly("person a:trades:false", "person b:holdings:false", "person c:holdings:false");
        // Version 47: an answer to a month stays one, and a price keeps its value with room for more decimals
        assertThat(jdbc.queryForMap("select state, term_date from savings_plan_runs"))
                .containsEntry("state", "DONE").containsEntry("term_date", null);
        assertThat(jdbc.queryForList("select distinct price from security_trades", java.math.BigDecimal.class))
                .containsExactly(new java.math.BigDecimal("100.000000000000"));
        List<String> kinds = jdbc.queryForList("select kind from security_trades order by owner_id, kind", String.class);
        assertThat(kinds).containsExactly("BUY", "HOLDING", "HOLDING");
        // 0 units only for a holding
        assertThat(jdbc.update("update security_trades set units = 0 where kind = 'HOLDING'")).isEqualTo(2);
        assertThatThrownBy(() -> jdbc.update("update security_trades set units = 0 where kind = 'BUY'"))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("update security_trades set kind = 'OPENING'"))
                .isInstanceOf(DataIntegrityViolationException.class);
        String value = "insert into depot_values (owner_id, account_id, value_date, amount) "
                + "select owner_id, id, date '2026-12-01', 500 from bank_accounts";
        assertThat(jdbc.update(value)).isEqualTo(3);
        assertThatThrownBy(() -> jdbc.update(value)).isInstanceOf(DataIntegrityViolationException.class);
    }

    /** R72: an OPENING after other trades added its units; it now has the sum, so no number changes. */
    @Test
    void openingsAfterOtherTradesAreConvertedToTheirSum() {
        Flyway.configure().dataSource(dataSource).target("45").load().migrate();
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        jdbc.update("insert into users (email, password_hash, display_name, role, created_at) "
                + "values ('person-a@example.test', 'x', 'Person A', 'USER', current_timestamp)");
        jdbc.update("insert into bank_accounts (owner_id, name, default_account, role) "
                + "select id, n.name, false, 'DEPOT' from users, (values ('Depot A'), ('Depot B')) as n(name)");
        for (String name : List.of("Zweimal", "Nach Kauf", "Mit Verkauf", "Alles verkauft", "Zwei Depots")) {
            jdbc.update("insert into assets (owner_id, name, asset_class, sri, sri_source, price_mode) "
                    + "select id, ?, 'ETF', 4, 'KID', 'MANUAL' from users", name);
        }
        opening(jdbc, "Zweimal", "Depot A", "2026-01-01", "OPENING", "10", "100", "0");
        opening(jdbc, "Zweimal", "Depot A", "2026-01-01", "OPENING", "5", "130", "0");
        // Entered later, but dated before: the date counts first
        opening(jdbc, "Nach Kauf", "Depot A", "2026-03-01", "OPENING", "3", "50", "0");
        opening(jdbc, "Nach Kauf", "Depot A", "2026-02-01", "BUY", "4", "10", "2");
        opening(jdbc, "Mit Verkauf", "Depot A", "2026-01-01", "BUY", "10", "10", "0");
        opening(jdbc, "Mit Verkauf", "Depot A", "2026-02-01", "SELL", "4", "20", "0");
        opening(jdbc, "Mit Verkauf", "Depot A", "2026-03-01", "OPENING", "6", "30", "0");
        opening(jdbc, "Mit Verkauf", "Depot A", "2026-04-01", "SELL", "6", "40", "0");
        opening(jdbc, "Mit Verkauf", "Depot A", "2026-05-01", "OPENING", "1", "40", "0");
        opening(jdbc, "Alles verkauft", "Depot A", "2026-01-01", "BUY", "2", "10", "0");
        opening(jdbc, "Alles verkauft", "Depot A", "2026-02-01", "SELL", "2", "20", "0");
        opening(jdbc, "Alles verkauft", "Depot A", "2026-03-01", "OPENING", "3", "7.123456", "0");
        opening(jdbc, "Zwei Depots", "Depot A", "2026-01-01", "OPENING", "1", "10", "0");
        opening(jdbc, "Zwei Depots", "Depot B", "2026-02-01", "OPENING", "2", "20", "0");

        Flyway.configure().dataSource(dataSource).load().migrate();

        // units and cost: the sums under the old rule
        assertHoldings(jdbc, "Zweimal", "15", "1650.00");
        assertHoldings(jdbc, "Nach Kauf", "7", "192.00");
        // 100 - 40 + 180 = 240 for 12; - 120; + 40
        assertHoldings(jdbc, "Mit Verkauf", "7", "160.00");
        assertHoldings(jdbc, "Alles verkauft", "3", "21.37");
        assertThat(jdbc.queryForList("select units from security_trades t join assets a on a.id = t.asset_id "
                + "where a.name = 'Zwei Depots' order by t.id", java.math.BigDecimal.class))
                .usingElementComparator(java.math.BigDecimal::compareTo)
                .containsExactly(new java.math.BigDecimal("1"), new java.math.BigDecimal("2"));
        assertThat(jdbc.queryForObject("select max(amount) from security_trades t join assets a on a.id = t.asset_id "
                + "where a.name = 'Zweimal'", java.math.BigDecimal.class)).isEqualByComparingTo("1650");
    }

    private static void opening(JdbcTemplate jdbc, String asset, String depot, String date, String kind, String units,
            String price, String fee) {
        jdbc.update("insert into security_trades (owner_id, asset_id, depot_account_id, trade_date, kind, units, price, amount, fee) "
                        + "select a.owner_id, a.id, b.id, cast(? as date), ?, ?, ?, 0, ? "
                        + "from assets a, bank_accounts b where a.name = ? and b.name = ?",
                date, kind, new java.math.BigDecimal(units), new java.math.BigDecimal(price),
                new java.math.BigDecimal(fee), asset, depot);
    }

    private static void assertHoldings(JdbcTemplate jdbc, String asset, String units, String cost) {
        List<Holdings.Trade> trades = jdbc.query("select t.* from security_trades t join assets a on a.id = t.asset_id "
                        + "where a.name = ? order by t.trade_date, t.id",
                (rs, i) -> new Holdings.Trade(rs.getDate("trade_date").toLocalDate(),
                        Holdings.TradeKind.valueOf(rs.getString("kind")), rs.getBigDecimal("units"),
                        rs.getBigDecimal("price"), rs.getBigDecimal("fee")), asset);
        Holdings holdings = Holdings.of(trades, java.time.LocalDate.MAX);
        assertThat(holdings.units()).as(asset).isEqualByComparingTo(units);
        assertThat(holdings.cost()).as(asset).isEqualByComparingTo(cost);
    }

    /** Version 52 (R109): what was entered before the update stays in the balance of its day. */
    @Test
    void balancesOfBeforeContainTheBookingsOfTheirDay() {
        Flyway.configure().dataSource(dataSource).target("50").load().migrate();
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        jdbc.update("insert into users (email, password_hash, display_name, role, created_at) "
                + "values ('person-a@example.test', 'x', 'Person A', 'USER', current_timestamp)");
        jdbc.update("insert into bank_accounts (owner_id, name, default_account, role) select id, 'Depot', false, 'DEPOT' from users");
        jdbc.update("insert into account_balances (owner_id, account_id, balance_date, amount) "
                + "select owner_id, id, date '2026-12-01', 500 from bank_accounts");
        jdbc.update("insert into depot_values (owner_id, account_id, value_date, amount) "
                + "select owner_id, id, date '2026-12-01', 500 from bank_accounts");
        jdbc.update("insert into transactions (owner_id, account_id, booking_date, amount, description, transfer) "
                + "select owner_id, id, date '2026-12-01', 20, 'Einzahlung', true from bank_accounts");

        Flyway.configure().dataSource(dataSource).load().migrate();

        Long last = jdbc.queryForObject("select max(id) from transactions", Long.class);
        assertThat(jdbc.queryForObject("select last_transaction_id from account_balances", Long.class)).isEqualTo(last);
        assertThat(jdbc.queryForObject("select last_transaction_id from depot_values", Long.class)).isEqualTo(last);
    }
}
