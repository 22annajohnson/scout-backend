package com.scout.backend;

import java.nio.file.*;
import java.sql.*;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import static org.assertj.core.api.Assertions.*;

@EnabledIfEnvironmentVariable(named="TEST_POSTGRES", matches="true")
class SwipePhotoMigrationTests {
    @Test void generatedCutoverAndRollbackAreRepeatableAndRefuseChangedProfilesOrPhotos() throws Exception {
        String url=System.getenv("DATABASE_URL");
        assertThat(url).matches("jdbc:postgresql://(localhost|127\\.0\\.0\\.1):[0-9]+/scout_test");
        var admin=new DriverManagerDataSource(url,System.getenv("DATABASE_USERNAME"),System.getenv("DATABASE_PASSWORD"));
        Path forward=Files.createTempFile("scout-storage-forward", ".sql");
        Path rollback=Files.createTempFile("scout-storage-rollback", ".sql");
        var process=new ProcessBuilder("python3","-B","-c",
            "import sys;sys.path.insert(0,'scripts');import swipe_photo_storage as s;from pathlib import Path;"+
            "Path(sys.argv[1]).write_text(s.sql(s.assets()));Path(sys.argv[2]).write_text(s.sql(s.assets(),True))",
            forward.toString(),rollback.toString()).inheritIO().start();
        assertThat(process.waitFor()).isZero();
        try(var c=admin.getConnection()) {
            c.createStatement().execute(Files.readString(Path.of("db/migrations/V001__onboarding.sql")));
            try {
                for(String name:List.of("V002__onboarding_optional_data.sql","V003__swipe.sql","V004__swipe_matches.sql","V005__swipe_photo_storage.sql"))
                    c.createStatement().execute(Files.readString(Path.of("db/migrations/"+name)));
                String cutover=Files.readString(forward),restore=Files.readString(rollback);
                c.createStatement().execute(cutover);
                c.createStatement().execute(cutover);
                try(var rows=c.createStatement().executeQuery("SELECT count(*),count(DISTINCT object_key),count(jpeg) FROM app.swipe_photo")) {
                    rows.next();assertThat(rows.getInt(1)).isEqualTo(9);assertThat(rows.getInt(2)).isEqualTo(3);assertThat(rows.getInt(3)).isZero();
                }
                c.createStatement().execute(restore);
                c.createStatement().execute(restore);
                try(var rows=c.createStatement().executeQuery("SELECT count(jpeg),count(object_key) FROM app.swipe_photo")) {
                    rows.next();assertThat(rows.getInt(1)).isEqualTo(9);assertThat(rows.getInt(2)).isZero();
                }
                c.createStatement().execute(cutover);
                c.createStatement().execute("UPDATE app.swipe_profile SET development_profile=false WHERE name='Demo player B'");
                assertThatThrownBy(()->c.createStatement().execute(cutover)).isInstanceOf(SQLException.class);
                c.createStatement().execute("ROLLBACK");
                c.createStatement().execute("UPDATE app.swipe_profile SET development_profile=true WHERE name='Demo player B'");
                c.createStatement().execute(restore);
                c.createStatement().execute("UPDATE app.swipe_photo SET jpeg=decode('010203','hex') WHERE position=0");
                assertThatThrownBy(()->c.createStatement().execute(cutover)).isInstanceOf(SQLException.class);
                c.createStatement().execute("ROLLBACK");
                try(var rows=c.createStatement().executeQuery("SELECT count(object_key) FROM app.swipe_photo")) {rows.next();assertThat(rows.getInt(1)).isZero();}
                assertThatThrownBy(()->c.createStatement().execute("UPDATE app.swipe_photo SET jpeg=NULL,object_key='../other',object_sha256=repeat('a',64),object_bytes=3"))
                    .isInstanceOf(SQLException.class);
            } finally {c.createStatement().execute("DROP SCHEMA app CASCADE; DROP ROLE scout_app_runtime");}
        } finally {Files.deleteIfExists(forward);Files.deleteIfExists(rollback);}
    }
}
