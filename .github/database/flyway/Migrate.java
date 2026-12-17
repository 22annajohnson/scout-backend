import java.sql.DriverManager;
import org.flywaydb.core.Flyway;

class Migrate {
    public static void main(String[] args) throws Exception {
        String user = System.getenv("PGUSER"), host = System.getenv("PGHOST");
        boolean local = args[0].equals("test");
        if (local ? !("127.0.0.1".equals(host) && "postgres".equals(user))
                : !("postgres.lrcpifrphqymisfdltue".equals(user)
                    && host.matches("aws-[0-9]+-[a-z0-9-]+\\.pooler\\.supabase\\.com")))
            throw new IllegalStateException("Unexpected migration target");
        String url = local ? "jdbc:postgresql://127.0.0.1:" + Integer.parseInt(System.getenv("PGPORT")) + "/scout_audit"
            : "jdbc:postgresql://" + host + ":5432/postgres?sslmode=verify-full&sslrootcert=" + System.getenv("PGSSLROOTCERT");
        String password = System.getenv("PGPASSWORD");
        var flyway = Flyway.configure().dataSource(url,user,password)
            .schemas("scout_migrations").createSchemas(true).cleanDisabled(true)
            .locations("filesystem:db/migrations", "filesystem:db/development/persona").validateMigrationNaming(true)
            .baselineOnMigrate(false).baselineVersion("11").placeholderReplacement(false)
            .ignoreMigrationPatterns(new String[0]).load();
        try (var connection = DriverManager.getConnection(url,user,password);
             var query = connection.createStatement();
             var rows = query.executeQuery("SELECT to_regnamespace('scout_migrations') IS NULL")) {
            rows.next();
            if (rows.getBoolean(1)) {
                if (!local && !args[0].equals("verified-baseline"))
                    throw new IllegalStateException("V011 verification required");
                flyway.baseline();
            } else {
                try (var check = connection.createStatement();
                     var history = check.executeQuery("""
                         SELECT 1 FROM scout_migrations.flyway_schema_history
                         WHERE type='BASELINE' AND version='11' AND success
                         """)) {
                    if (!history.next()) throw new IllegalStateException("Missing V011 baseline");
                }
            }
        }
        var result = flyway.migrate();
        flyway.validate();
        System.out.println("Applied migrations: " + result.migrationsExecuted);
    }
}
