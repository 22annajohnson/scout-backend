package com.scout.backend;
import com.scout.backend.domain.onboarding.*;
import com.scout.backend.infrastructure.onboarding.JdbcOnboardingRepository;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.DelegatingDataSource;
import java.sql.*;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import static org.assertj.core.api.Assertions.*;

/** Runs only against the disposable loopback scout_test database, never Supabase. */
@EnabledIfEnvironmentVariable(named="TEST_POSTGRES",matches="true")
class OnboardingRepositoryTests {
    @Test void isolatedRetriesPhotoAndAtomicCompletion() throws Exception {
        String url=System.getenv("DATABASE_URL");
        assertThat(url).matches("jdbc:postgresql://(localhost|127\\.0\\.0\\.1):[0-9]+/scout_test");
        var admin=new DriverManagerDataSource(url,System.getenv("DATABASE_USERNAME"),System.getenv("DATABASE_PASSWORD"));
        try(var c=admin.getConnection()) {
            c.createStatement().execute(Files.readString(Path.of("db/migrations/V001__onboarding.sql")));
            try {
                c.createStatement().execute(Files.readString(Path.of("db/migrations/V002__onboarding_optional_data.sql")));
                var restricted=new DelegatingDataSource(admin) {
                    @Override public Connection getConnection() throws SQLException { var connection=super.getConnection();connection.createStatement().execute("SET ROLE scout_app_runtime");return connection; }
                };
                var repo=new JdbcOnboardingRepository(restricted);var alice=UUID.randomUUID();var bob=UUID.randomUUID();
                assertThat(repo.read(alice).revision()).isZero();assertThat(count(c,"onboarding_draft")).isZero();
                var start=cmd(0,OnboardingCommand.Action.start,null,null,null,null,null,null);
                var state=repo.submit(alice,start);assertThat(repo.submit(alice,start)).isEqualTo(state);
                assertThat(repo.read(bob).revision()).isZero();
                assertThatThrownBy(()->repo.submit(alice,new OnboardingCommand(start.idempotencyKey(),1,OnboardingCommand.Action.back,null,null,null,null,null,null))).hasMessage("idempotency_conflict");
                assertThatThrownBy(()->repo.submit(alice,cmd(0,OnboardingCommand.Action.start,null,null,null,null,null,null))).hasMessage("revision_conflict");
                assertThatThrownBy(()->repo.submit(alice,cmd(1,OnboardingCommand.Action.saveBasics,"A",17,null,null,null,null))).hasMessage("invalid_input");
                assertThat(repo.read(alice).revision()).isEqualTo(1);
                repo.submit(alice,cmd(1,OnboardingCommand.Action.saveBasics,"Alice",18,null,null,null,null));
                state=repo.submit(alice,cmd(2,OnboardingCommand.Action.saveLocation,null,null,null,40.12345,-73.98765,null));
                assertThat(state.latitude()).isEqualTo(40.12);
                repo.submit(alice,cmd(3,OnboardingCommand.Action.saveSport,null,null,"pickleball",null,null,null));
                UUID photoKey=UUID.randomUUID();byte[] jpeg={1,2,3};
                assertThat(repo.upload(alice,photoKey,4,jpeg).revision()).isEqualTo(5);
                assertThat(repo.upload(alice,photoKey,4,jpeg).id()).isEqualTo(photoKey);
                assertThat(repo.read(alice).photoId()).isEqualTo(photoKey);
                assertThatThrownBy(()->repo.photo(bob,photoKey)).hasMessage("photo_not_found");
                assertThatThrownBy(()->repo.upload(alice,photoKey,4,new byte[]{4})).hasMessage("idempotency_conflict");
                UUID replacement=UUID.randomUUID();repo.upload(alice,replacement,5,new byte[]{4,5,6});
                assertThatThrownBy(()->repo.upload(alice,photoKey,4,jpeg)).hasMessage("photo_superseded");
                var finish=cmd(6,OnboardingCommand.Action.savePhoto,null,null,null,null,null,replacement);
                c.createStatement().execute("ALTER TABLE app.starter_profile ADD CONSTRAINT forced_failure CHECK(false)");
                assertThatThrownBy(()->repo.submit(alice,finish)).hasMessage("storage_unavailable");
                assertThat(repo.read(alice).completed()).isFalse();assertThat(repo.read(alice).revision()).isEqualTo(6);
                c.createStatement().execute("ALTER TABLE app.starter_profile DROP CONSTRAINT forced_failure");
                var done=repo.submit(alice,finish);assertThat(done.completed()).isTrue();assertThat(repo.submit(alice,finish)).isEqualTo(done);
                assertThat(count(c,"starter_profile")).isEqualTo(1);
                assertThatThrownBy(()->repo.upload(alice,UUID.randomUUID(),done.revision(),jpeg)).hasMessage("invalid_transition");
                try(var runtime=restricted.getConnection()) { for(String table:List.of("onboarding_draft","onboarding_submission","starter_profile","onboarding_photo"))assertThat(count(runtime,table)).isZero(); }
                assertThat(repo.submit(bob,start).revision()).isEqualTo(1);
                assertThat(repo.read(alice).completed()).isTrue();
            } finally {c.createStatement().execute("DROP SCHEMA app CASCADE; DROP ROLE scout_app_runtime");}
        }
    }
    private OnboardingCommand cmd(long revision,OnboardingCommand.Action action,String name,Integer age,String sport,Double lat,Double lon,UUID photo) {
        return new OnboardingCommand(UUID.randomUUID(),revision,action,name,age,sport,lat,lon,photo);
    }
    private int count(Connection connection,String table)throws SQLException {try(var rows=connection.createStatement().executeQuery("SELECT count(*) FROM app."+table)){rows.next();return rows.getInt(1);}}
}
