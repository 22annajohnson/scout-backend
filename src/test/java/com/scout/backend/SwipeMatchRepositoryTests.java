package com.scout.backend;

import com.scout.backend.domain.swipe.SwipeRepository.*;
import com.scout.backend.infrastructure.swipe.JdbcSwipeRepository;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.DelegatingDataSource;
import java.sql.*;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import static org.assertj.core.api.Assertions.*;

@EnabledIfEnvironmentVariable(named="TEST_POSTGRES",matches="true")
class SwipeMatchRepositoryTests {
    @Test void reciprocalLikesAreScopedAtomicAndReplayStable() throws Exception {
        String url=System.getenv("DATABASE_URL");
        assertThat(url).matches("jdbc:postgresql://(localhost|127\\.0\\.0\\.1):[0-9]+/scout_test");
        var admin=new DriverManagerDataSource(url,System.getenv("DATABASE_USERNAME"),System.getenv("DATABASE_PASSWORD"));
        try(var c=admin.getConnection()) {
            c.createStatement().execute(Files.readString(Path.of("db/migrations/V001__onboarding.sql")));
            try {
                for(String migration:List.of("V002__onboarding_optional_data.sql","V003__swipe.sql","V004__swipe_matches.sql","V005__swipe_photo_storage.sql","V006__match_inbox.sql"))
                    c.createStatement().execute(Files.readString(Path.of("db/migrations/"+migration)));
                var restricted=new DelegatingDataSource(admin) {
                    @Override public Connection getConnection() throws SQLException {
                        var connection=super.getConnection();connection.createStatement().execute("SET ROLE scout_app_runtime");return connection;
                    }
                };
                var repo=new JdbcSwipeRepository(restricted);
                UUID alice=UUID.randomUUID(),bob=UUID.randomUUID(),carol=UUID.randomUUID();
                for(UUID id:List.of(alice,bob,carol)) publish(c,id);
                assertThat(repo.candidates(alice)).allMatch(candidate->!candidate.incomingLike());
                var first=new Command(UUID.randomUUID(),alice,Decision.like);
                var before=repo.submit(bob,first);
                assertThat(before.matchStatus()).isEqualTo("none");assertThat(before.matchId()).isNull();
                assertThat(repo.candidates(alice)).filteredOn(candidate->candidate.id().equals(bob)).singleElement().extracting(Candidate::incomingLike).isEqualTo(true);
                assertThat(repo.candidates(carol)).allMatch(candidate->!candidate.incomingLike());
                var pass=new Command(UUID.randomUUID(),alice,Decision.pass);repo.submit(carol,pass);
                assertThat(repo.candidates(alice)).filteredOn(candidate->candidate.id().equals(carol)).singleElement().extracting(Candidate::incomingLike).isEqualTo(false);
                var mutual=new Command(UUID.randomUUID(),bob,Decision.like);
                c.createStatement().execute("ALTER TABLE app.swipe_match ADD CONSTRAINT forced_failure CHECK(false)");
                assertThatThrownBy(()->repo.submit(alice,mutual)).hasMessage("storage_unavailable");
                assertThat(repo.candidates(alice)).extracting(Candidate::id).contains(bob);
                assertThat(count(c,"swipe_like")).isEqualTo(1);
                c.createStatement().execute("ALTER TABLE app.swipe_match DROP CONSTRAINT forced_failure");
                var match=repo.submit(alice,mutual);
                assertThat(match.matchStatus()).isEqualTo("matched");assertThat(match.matchId()).isNotNull();
                assertThat(repo.submit(alice,mutual)).isEqualTo(match);
                assertThat(repo.submit(bob,first)).isEqualTo(before); // immutable receipt, even when a later match exists
                var refreshed=repo.submit(bob,new Command(UUID.randomUUID(),alice,Decision.like));
                assertThat(refreshed.matchStatus()).isEqualTo("none");assertThat(refreshed.matchId()).isNull();
                assertThat(repo.submit(alice,new Command(UUID.randomUUID(),bob,Decision.like)).matchId()).isNull();
                assertThat(repo.submit(alice,mutual)).isEqualTo(match);
                assertThat(count(c,"swipe_match")).isEqualTo(1);
                // A third user cannot read either party's likes or match.
                try(var runtime=restricted.getConnection()) {
                    assertThat(count(runtime,"swipe_like")).isZero();assertThat(count(runtime,"swipe_match")).isZero();
                    runtime.createStatement().execute("SELECT set_config('scout.actor','"+carol+"',false)");
                    assertThat(count(runtime,"swipe_like")).isZero();assertThat(count(runtime,"swipe_match")).isZero();
                    assertThatThrownBy(()->runtime.createStatement().execute("INSERT INTO app.swipe_like(sender_user_id,recipient_user_id,candidate_id) VALUES ('"+carol+"','"+alice+"','"+alice+"')"))
                        .isInstanceOf(SQLException.class); // pass cannot be forged into a like
                    UUID low=carol.toString().compareTo(bob.toString())<0?carol:bob, high=low.equals(carol)?bob:carol;
                    assertThatThrownBy(()->runtime.createStatement().execute("INSERT INTO app.swipe_match(match_id,user_low,user_high) VALUES ('"+UUID.randomUUID()+"','"+low+"','"+high+"')"))
                        .isInstanceOf(SQLException.class); // no reciprocal likes
                }
                c.createStatement().execute("UPDATE app.swipe_profile SET active=false WHERE candidate_id='"+bob+"'");
                assertThat(repo.submit(alice,mutual)).isEqualTo(match);
                // Simultaneous reciprocal likes may require a serialization retry, but
                // must converge on one match without changing either request key.
                UUID dana=UUID.randomUUID(),eli=UUID.randomUUID();
                publish(c,dana);publish(c,eli);
                var danaLike=new Command(UUID.randomUUID(),eli,Decision.like);
                var eliLike=new Command(UUID.randomUUID(),dana,Decision.like);
                var start=new java.util.concurrent.CountDownLatch(1);
                try(var pool=java.util.concurrent.Executors.newFixedThreadPool(2)) {
                    var left=pool.submit(()->{start.await();return retry(repo,dana,danaLike);});
                    var right=pool.submit(()->{start.await();return retry(repo,eli,eliLike);});
                    start.countDown();
                    var receipts=List.of(left.get(10,java.util.concurrent.TimeUnit.SECONDS),right.get(10,java.util.concurrent.TimeUnit.SECONDS));
                    assertThat(receipts).anyMatch(receipt->receipt.matchStatus().equals("matched"));
                    assertThat(count(c,"swipe_match")).isEqualTo(2);
                    assertThat(count(c,"match_event")).isEqualTo(4);
                    assertThat(receipts.stream().filter(receipt->receipt.matchStatus().equals("matched")).count()).isEqualTo(1);
                    assertThat(repo.submit(dana,danaLike)).isEqualTo(receipts.get(0));
                    assertThat(repo.submit(eli,eliLike)).isEqualTo(receipts.get(1));
                }
            } finally {c.createStatement().execute("DROP SCHEMA app CASCADE; DROP ROLE scout_app_runtime");}
        }
    }
    private static void publish(Connection c,UUID id)throws SQLException {
        try(var q=c.prepareStatement("INSERT INTO app.starter_profile(user_id,first_name,age,sport_id) VALUES (?,'Test',28,'pickleball')")){q.setObject(1,id);q.executeUpdate();}
        try(var q=c.prepareStatement("INSERT INTO app.swipe_profile(candidate_id,user_id,name,age,sport_id,published) VALUES (?,?,'Test',28,'pickleball',true)")){q.setObject(1,id);q.setObject(2,id);q.executeUpdate();}
        try(var q=c.prepareStatement("INSERT INTO app.swipe_photo(candidate_id,photo_id,position,accessibility_label,jpeg) VALUES (?,?,0,'Test',?)")){q.setObject(1,id);q.setObject(2,UUID.randomUUID());q.setBytes(3,new byte[]{1,2,3});q.executeUpdate();}
    }
    private static Receipt retry(JdbcSwipeRepository repo,UUID actor,Command command) {
        for(int attempt=0;attempt<5;attempt++) {
            try {return repo.submit(actor,command);}
            catch(RuntimeException failure) {
                if(!"storage_unavailable".equals(failure.getMessage())||attempt==4)throw failure;
            }
        }
        throw new AssertionError("Retry loop exhausted");
    }
    private static int count(Connection c,String table)throws SQLException {
        try(var rows=c.createStatement().executeQuery("SELECT count(*) FROM app."+table)){rows.next();return rows.getInt(1);}
    }
}
