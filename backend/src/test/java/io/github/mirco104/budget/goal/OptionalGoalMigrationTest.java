package io.github.mirco104.budget.goal;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

/** Section 31.3: version 51 keeps every saving goal with its stand and every assigned leftover. */
class OptionalGoalMigrationTest {

    // H2 binds check constraints to the session that created them, so Flyway and the test share one connection
    private final SingleConnectionDataSource dataSource = new SingleConnectionDataSource(
            "jdbc:h2:mem:optional-goal-migration;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH",
            "sa", "", true);

    @AfterEach
    void closeDatabase() {
        dataSource.destroy();
    }

    // Version 50 remembers the stand of the goals of section 27, PotConversion works out the difference later
    @Test
    void everyGoalStaysOnAnUpdateFromBeforeSection30() {
        JdbcTemplate jdbc = migrateTo("49");
        users(jdbc);
        goal(jdbc, "Notgroschen", null, "Notgroschen");
        goal(jdbc, "Urlaub", 500, "Urlaub");
        jdbc.update("""
                insert into pot_openings (owner_id, pot, opened_on)
                select owner_id, concat('G:', id), current_date from saving_goals""");

        migrateTo("51");

        assertThat(goals(jdbc)).containsExactly("Notgroschen", "Urlaub");
        assertThat(jdbc.queryForObject("select count(*) from pot_adjustments where pending_stand is not null", Integer.class))
                .isEqualTo(2);
    }

    // Section 30 made a goal for every Sparrate, with or without an entry; it looks like one of the user
    @Test
    void everyGoalOfSection30StaysWithItsStand() {
        JdbcTemplate jdbc = migrateTo("50");
        users(jdbc);
        goal(jdbc, "Mit Betrag", 500, "Mit Betrag");
        goal(jdbc, "Ohne Eintrag", null, "Ohne Eintrag");
        goal(jdbc, "Übernommen", null, "Übernommen");
        goal(jdbc, "Von Hand", null, "Von Hand");
        jdbc.update("""
                insert into pot_adjustments (owner_id, saving_goal_id, entry_date, kind, amount)
                select owner_id, id, current_date, case when name = 'Von Hand' then 'MANUAL' else 'TAKEN_OVER' end, 40
                from saving_goals where name in ('Übernommen', 'Von Hand')""");
        jdbc.update("""
                insert into month_closings (owner_id, closing_month, amount, saving_goal_id)
                select owner_id, date '2026-10-01', 90, id from saving_goals where name = 'Von Hand'""");
        jdbc.update("""
                insert into month_closings (owner_id, closing_month, amount)
                select id, date '2026-11-01', 40 from users""");

        migrateTo("51");

        assertThat(goals(jdbc)).containsExactly("Mit Betrag", "Ohne Eintrag", "Von Hand", "Übernommen");
        assertThat(jdbc.queryForObject("select count(*) from planned_items where saving_goal_id is not null", Integer.class))
                .isEqualTo(4);
        // What a stand is made of: the entries and the assigned leftovers; a month closed without a goal means nothing
        assertThat(jdbc.queryForList("select amount from pot_adjustments", Integer.class)).containsExactly(40, 40);
        assertThat(jdbc.queryForList("select amount from month_closings", Integer.class)).containsExactly(90);
    }

    private JdbcTemplate migrateTo(String version) {
        Flyway.configure().dataSource(dataSource).target(version).load().migrate();
        return new JdbcTemplate(dataSource);
    }

    private static void users(JdbcTemplate jdbc) {
        jdbc.update("""
                insert into users (email, password_hash, display_name, role, created_at)
                values ('person-a@example.test', 'x', 'Person A', 'USER', current_timestamp)""");
        jdbc.update("""
                insert into bank_accounts (owner_id, name, default_account, role, archived)
                select id, 'Girokonto', true, 'EVERYDAY', false from users""");
    }

    private static List<String> goals(JdbcTemplate jdbc) {
        return jdbc.queryForList("select name from saving_goals where archived = false order by name", String.class);
    }

    private static void goal(JdbcTemplate jdbc, String name, Integer target, String rate) {
        jdbc.update("""
                insert into saving_goals (owner_id, name, target_amount, account_id)
                select owner_id, ?, ?, id from bank_accounts""", name, target);
        jdbc.update("""
                insert into planned_items (owner_id, item_key, name, amount, saving, account_id, saving_goal_id,
                    rhythm_unit, rhythm_count, anchor_date, entry_mode, workdays_only, valid_from, auto_from)
                select g.owner_id, random_uuid(), ?, -50, true, g.account_id, g.id, 'MONTH', 1, date '2026-01-05',
                    'TICK', false, date '2026-01-01', date '2026-01-01' from saving_goals g where g.name = ?""", rate, name);
    }
}
