package io.github.mirco104.budget.goal;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

/** Section 31.3: version 51 hides only the goals the app made for a Sparrate, and keeps every assigned leftover. */
class OptionalGoalMigrationTest {

    // H2 binds check constraints to the session that created them, so Flyway and the test share one connection
    private final SingleConnectionDataSource dataSource = new SingleConnectionDataSource(
            "jdbc:h2:mem:optional-goal-migration;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH",
            "sa", "", true);

    @AfterEach
    void closeDatabase() {
        dataSource.destroy();
    }

    // Before section 30 every goal was made by the user; version 50 only remembers its stand
    @Test
    void keepsEveryGoalOnAnUpdateFromBeforeSection30() {
        JdbcTemplate jdbc = migrateTo("49");
        users(jdbc);
        goal(jdbc, "Notgroschen", null, null, "Notgroschen");
        goal(jdbc, "Urlaub", 500, null, "Urlaub");
        jdbc.update("""
                insert into pot_openings (owner_id, pot, opened_on)
                select owner_id, concat('G:', id), current_date from saving_goals""");

        migrateTo("51");

        assertThat(jdbc.queryForObject("select count(*) from pot_adjustments where pending_stand is not null", Integer.class))
                .isEqualTo(2);
        assertThat(archived(jdbc)).isEmpty();
    }

    @Test
    void hidesOnlyTheGoalsTheAppMadeForASparrate() {
        JdbcTemplate jdbc = migrateTo("50");
        users(jdbc);
        goal(jdbc, "ETF Reserve", null, null, " etf reserve");
        goal(jdbc, "Mit Betrag", 500, null, "Mit Betrag");
        goal(jdbc, "Mit Datum", null, "2027-07-31", "Mit Datum");
        goal(jdbc, "Urlaub", null, null, "Sparen");
        goal(jdbc, "Ohne Rate", null, null, null);
        goal(jdbc, "Mit Startstand", null, null, "Mit Startstand");
        goal(jdbc, "Von Hand", null, null, "Von Hand");
        goal(jdbc, "Noch offen", null, null, "Noch offen");
        goal(jdbc, "Ohne Eintrag", null, null, "Ohne Eintrag");
        jdbc.update("""
                insert into pot_adjustments (owner_id, saving_goal_id, entry_date, kind, amount)
                select owner_id, id, current_date, 'TAKEN_OVER', 40 from saving_goals
                where name not in ('Noch offen', 'Ohne Eintrag')""");
        jdbc.update("""
                insert into pot_adjustments (owner_id, saving_goal_id, entry_date, kind, pending_stand)
                select owner_id, id, current_date, 'TAKEN_OVER', 40 from saving_goals where name = 'Noch offen'""");
        jdbc.update("""
                insert into pot_adjustments (owner_id, saving_goal_id, entry_date, kind, amount)
                select owner_id, id, current_date, case when name = 'Von Hand' then 'MANUAL' else 'OPENING' end, 10
                from saving_goals where name in ('Mit Startstand', 'Von Hand')""");
        jdbc.update("""
                insert into month_closings (owner_id, closing_month, amount, saving_goal_id)
                select owner_id, date '2026-10-01', 90, id from saving_goals where name = 'Urlaub'""");
        jdbc.update("""
                insert into month_closings (owner_id, closing_month, amount)
                select id, date '2026-11-01', 40 from users""");

        migrateTo("51");

        assertThat(archived(jdbc)).containsExactly("ETF Reserve");
        // The Sparrate keeps its hidden goal, so past months do not change
        assertThat(jdbc.queryForObject("select count(*) from planned_items where saving_goal_id is not null", Integer.class))
                .isEqualTo(8);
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

    private static List<String> archived(JdbcTemplate jdbc) {
        return jdbc.queryForList("select name from saving_goals where archived = true", String.class);
    }

    private static void goal(JdbcTemplate jdbc, String name, Integer target, String date, String rate) {
        jdbc.update("""
                insert into saving_goals (owner_id, name, target_amount, target_date, account_id)
                select owner_id, ?, ?, cast(? as date), id from bank_accounts""", name, target, date);
        if (rate != null) {
            jdbc.update("""
                    insert into planned_items (owner_id, item_key, name, amount, saving, account_id, saving_goal_id,
                        rhythm_unit, rhythm_count, anchor_date, entry_mode, workdays_only, valid_from,
                        auto_from)
                    select g.owner_id, random_uuid(), ?, -50, true, g.account_id, g.id, 'MONTH', 1, date '2026-01-05',
                        'TICK', false, date '2026-01-01', date '2026-01-01' from saving_goals g where g.name = ?""", rate, name);
        }
    }
}
