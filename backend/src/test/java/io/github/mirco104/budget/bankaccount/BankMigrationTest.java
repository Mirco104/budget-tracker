package io.github.mirco104.budget.bankaccount;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

/**
 * Decision 130: version 45 turns the free text bank of accounts and exemption orders into one bank per owner and
 * trimmed name, case ignored. Runs the migrations on its own in-memory database.
 */
class BankMigrationTest {

    // H2 binds check constraints to the session that created them, so Flyway and the test share one connection
    private final SingleConnectionDataSource dataSource = new SingleConnectionDataSource(
            "jdbc:h2:mem:bank-migration;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH",
            "sa", "", true);

    @AfterEach
    void closeDatabase() {
        dataSource.destroy();
    }

    @Test
    void oneBankPerOwnerAndSpelling() {
        Flyway.configure().dataSource(dataSource).target("43").load().migrate();
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        jdbc.update("""
                insert into users (email, password_hash, display_name, role, created_at) values
                    ('person-a@example.test', 'x', 'Person A', 'USER', current_timestamp),
                    ('person-b@example.test', 'x', 'Person B', 'USER', current_timestamp)""");
        jdbc.update("""
                insert into bank_accounts (owner_id, name, default_account, bank)
                select u.id, n.name, false, n.bank from users u,
                    (values ('Depot', 'Bank A'), ('Tagesgeld', ' bank a '), ('Giro', null), ('Depot 2', 'Bank B'))
                        as n(name, bank)""");
        jdbc.update("""
                insert into exemption_orders (owner_id, tax_year, bank, amount)
                select u.id, n.tax_year, n.bank, n.amount from users u,
                    (values (2026, 'Bank A', 400.00), (2026, 'BANK A', 100.00), (2026, 'Bank C', 200.00))
                        as n(tax_year, bank, amount)
                where u.display_name = 'Person A'""");

        Flyway.configure().dataSource(dataSource).load().migrate();

        List<String> banks = jdbc.queryForList("""
                select u.display_name || ':' || b.name from banks b join users u on u.id = b.owner_id
                order by u.display_name, b.name""", String.class);
        assertThat(banks).containsExactly("Person A:Bank A", "Person A:Bank B", "Person A:Bank C",
                "Person B:Bank A", "Person B:Bank B");
        // V54: the banks of a user get colors in their order, the first of each user the first color
        List<Integer> colors = jdbc.queryForList("select color from banks order by owner_id, id", Integer.class);
        assertThat(colors).containsExactly(0, 1, 2, 0, 1);
        List<String> accounts = jdbc.queryForList("""
                select a.name || ':' || coalesce(b.name, '-') from bank_accounts a
                join users u on u.id = a.owner_id left join banks b on b.id = a.bank_id
                where u.display_name = 'Person B' order by a.name""", String.class);
        assertThat(accounts).containsExactly("Depot:Bank A", "Depot 2:Bank B", "Giro:-", "Tagesgeld:Bank A");
        Integer wrongOwner = jdbc.queryForObject("""
                select count(*) from bank_accounts a join banks b on b.id = a.bank_id where b.owner_id <> a.owner_id""",
                Integer.class);
        assertThat(wrongOwner).isZero();
        // Two spellings in one year: the first order stays
        List<String> orders = jdbc.queryForList("""
                select b.name || ':' || o.amount from exemption_orders o join banks b on b.id = o.bank_id
                order by b.name""", String.class);
        assertThat(orders).containsExactly("Bank A:400.00", "Bank C:200.00");
    }
}
