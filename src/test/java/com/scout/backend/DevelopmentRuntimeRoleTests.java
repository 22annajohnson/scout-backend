package com.scout.backend;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.sql.SQLException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import static org.assertj.core.api.Assertions.*;

/** Explicit opt-in and loopback-only guard: never run provisioning tests against Supabase. */
@EnabledIfEnvironmentVariable(named = "TEST_POSTGRES", matches = "true")
class DevelopmentRuntimeRoleTests {
    @Test void connectivityRoleHasNoApplicationOrAdministrativeAccess() throws Exception {
        String url = System.getenv("DATABASE_URL");
        assertThat(url).matches("jdbc:postgresql://(localhost|127\\.0\\.0\\.1):[0-9]+/scout_test");
        try (var c = DriverManager.getConnection(url, System.getenv("DATABASE_USERNAME"), System.getenv("DATABASE_PASSWORD"));
             var s = c.createStatement()) {
            s.execute(Files.readString(Path.of("db/operations/create-development-runtime-role.sql")));
            try {
                try (var r = s.executeQuery("SELECT rolcanlogin, rolsuper, rolcreatedb, rolcreaterole, rolreplication, rolbypassrls, rolinherit, rolconnlimit FROM pg_roles WHERE rolname='scout_dev_runtime'")) {
                    assertThat(r.next()).isTrue();
                    assertThat(r.getBoolean(1)).isTrue();
                    for (int i=2;i<=7;i++) assertThat(r.getBoolean(i)).isFalse();
                    assertThat(r.getInt(8)).isEqualTo(5);
                }
                s.execute("CREATE SCHEMA render_probe; REVOKE ALL ON SCHEMA render_probe FROM PUBLIC; CREATE TABLE render_probe.private_data (id integer)");
                s.execute("SET ROLE scout_dev_runtime");
                try (var r=s.executeQuery("SELECT 1")) { assertThat(r.next()).isTrue(); assertThat(r.getInt(1)).isEqualTo(1); }
                assertThatThrownBy(() -> s.execute("SELECT * FROM render_probe.private_data"))
                        .isInstanceOf(SQLException.class).extracting(e -> ((SQLException)e).getSQLState()).isEqualTo("42501");
                assertThatThrownBy(() -> s.execute("CREATE ROLE forbidden_role"))
                        .isInstanceOf(SQLException.class).extracting(e -> ((SQLException)e).getSQLState()).isEqualTo("42501");
            } finally {
                s.execute("RESET ROLE; DROP SCHEMA IF EXISTS render_probe CASCADE; REVOKE CONNECT ON DATABASE postgres FROM scout_dev_runtime; DROP ROLE scout_dev_runtime");
            }
        }
    }
}
