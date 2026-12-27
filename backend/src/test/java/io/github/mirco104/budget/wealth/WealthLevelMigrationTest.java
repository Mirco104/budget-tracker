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

        Flyway.configure().dataSource(dataSource).load().migrate();

        assertThat(jdbc.queryForList("select display_name || ':' || wealth_level || ':' || wealth_setup_done from users order by id",
                String.class)).map(s -> s.toLowerCase(java.util.Locale.ROOT))
                .containsExactly("person a:trades:false", "person b:holdings:false", "person c:holdings:false");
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
}
