package com.scout.backend;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import static org.assertj.core.api.Assertions.*;

/** Only the disposable CI database may receive this proposed migration. */
@EnabledIfEnvironmentVariable(named = "TEST_POSTGRES", matches = "true")
class OnboardingMigrationTests {
    @Test void restrictedRoleIsolatesEveryTableAndTransactionContext() throws Exception {
        String url = System.getenv("DATABASE_URL");
        assertThat(url).matches("jdbc:postgresql://(localhost|127\\.0\\.0\\.1):[0-9]+/scout_test");
        try (Connection c = DriverManager.getConnection(url, System.getenv("DATABASE_USERNAME"), System.getenv("DATABASE_PASSWORD"))) {
            c.createStatement().execute(Files.readString(Path.of("db/migrations/V001__onboarding.sql")));
            try {
                UUID alice = UUID.randomUUID(), bob = UUID.randomUUID();
                c.setAutoCommit(false);
                actor(c, alice);
                execute(c, "INSERT INTO app.onboarding_draft(user_id,revision,current_step,reached_step) VALUES (?,1,0,0)", alice);
                execute(c, "INSERT INTO app.starter_profile(user_id,first_name,age,sport_id) VALUES (?,'Alice',18,'pickleball')", alice);
                UUID key = UUID.randomUUID();
                execute(c, "INSERT INTO app.onboarding_submission(user_id,idempotency_key,request_sha256,result_json) VALUES (?,?,'" + "a".repeat(64) + "','{}')", alice, key);
                c.commit();
                for (String table : new String[]{"onboarding_draft", "starter_profile", "onboarding_submission"}) {
                    actor(c, bob);
                    assertThat(count(c, table)).isZero();
                    c.rollback();
                    actor(c, alice);
                    assertThat(count(c, table)).isEqualTo(1);
                    c.commit();
                    // Same physical pooled connection, restricted role but no actor: no leaked visibility.
                    c.createStatement().execute("SET LOCAL ROLE scout_app_runtime");
                    assertThat(count(c, table)).isZero();
                    c.rollback();
                }
                actor(c, bob);
                assertThat(execute(c, "UPDATE app.onboarding_draft SET revision=2 WHERE user_id=?", alice)).isZero();
                c.rollback();
                for (String sql : new String[]{
                    "INSERT INTO app.onboarding_draft(user_id,revision,current_step,reached_step) VALUES (?,1,0,0)",
                    "INSERT INTO app.starter_profile(user_id,first_name,age,sport_id) VALUES (?,'Other',18,'pickleball')",
                    "INSERT INTO app.onboarding_submission(user_id,idempotency_key,request_sha256,result_json) VALUES (?,'" + UUID.randomUUID() + "','" + "b".repeat(64) + "','{}')"}) {
                    actor(c, bob);
                    assertThatThrownBy(() -> execute(c, sql, alice)).isInstanceOf(SQLException.class)
                        .extracting(e -> ((SQLException)e).getSQLState()).isEqualTo("42501");
                    c.rollback();
                }
                actor(c, alice);
                assertThatThrownBy(() -> execute(c, "UPDATE app.onboarding_draft SET user_id=?", bob))
                    .isInstanceOf(SQLException.class);
                c.rollback();
                for (String assignment : new String[]{"age=17", "revision=0", "current_step=6", "sport_id='tennis'", "completed_at=now()"}) {
                    actor(c, alice);
                    assertThatThrownBy(() -> c.createStatement().executeUpdate("UPDATE app.onboarding_draft SET " + assignment))
                        .isInstanceOf(SQLException.class).extracting(e -> ((SQLException)e).getSQLState()).isEqualTo("23514");
                    c.rollback();
                }
                actor(c, alice);
                assertThatThrownBy(() -> execute(c, "INSERT INTO app.onboarding_submission(user_id,idempotency_key,request_sha256,result_json) VALUES (?,?,'" + "a".repeat(64) + "','{}')", alice, key))
                    .isInstanceOf(SQLException.class).extracting(e -> ((SQLException)e).getSQLState()).isEqualTo("23505");
                c.rollback();
                // Same key in a different account is independent.
                actor(c, bob);
                execute(c, "INSERT INTO app.onboarding_submission(user_id,idempotency_key,request_sha256,result_json) VALUES (?,?,'" + "a".repeat(64) + "','{}')", bob, key);
                c.commit();
            } finally {
                c.rollback();
                c.setAutoCommit(true);
                c.createStatement().execute("DROP SCHEMA app CASCADE; DROP ROLE scout_app_runtime");
            }
        }
    }
    private static void actor(Connection c, UUID actor) throws SQLException {
        c.createStatement().execute("SET LOCAL ROLE scout_app_runtime");
        execute(c, "SELECT set_config('scout.actor', ?, true)", actor.toString());
    }
    private static int count(Connection c, String table) throws SQLException {
        try (var s = c.createStatement(); var rs = s.executeQuery("SELECT count(*) FROM app." + table)) {
            rs.next(); return rs.getInt(1);
        }
    }
    private static int execute(Connection c, String sql, Object... values) throws SQLException {
        try (var s = c.prepareStatement(sql)) {
            for (int i=0; i<values.length; i++) s.setObject(i+1, values[i]);
            s.execute(); return s.getUpdateCount();
        }
    }
}
