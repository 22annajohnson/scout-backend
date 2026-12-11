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

/** Never connects to Supabase: isolated loopback scout_test only. */
@EnabledIfEnvironmentVariable(named="TEST_POSTGRES",matches="true")
class SwipeRepositoryTests {
    @Test void eligibilityIsolationRetriesAndRollback() throws Exception {
        String url=System.getenv("DATABASE_URL");
        assertThat(url).matches("jdbc:postgresql://(localhost|127\\.0\\.0\\.1):[0-9]+/scout_test");
        var admin=new DriverManagerDataSource(url,System.getenv("DATABASE_USERNAME"),System.getenv("DATABASE_PASSWORD"));
        try(var c=admin.getConnection()) {
            c.createStatement().execute(Files.readString(Path.of("db/migrations/V001__onboarding.sql")));
            try {
                c.createStatement().execute(Files.readString(Path.of("db/migrations/V002__onboarding_optional_data.sql")));
                c.createStatement().execute(Files.readString(Path.of("db/migrations/V003__swipe.sql")));
                c.createStatement().execute(Files.readString(Path.of("db/migrations/V004__swipe_matches.sql")));
                c.createStatement().execute(Files.readString(Path.of("db/migrations/V005__swipe_photo_storage.sql")));
                var restricted=new DelegatingDataSource(admin) {
                    @Override public Connection getConnection() throws SQLException {
                        var connection=super.getConnection();connection.createStatement().execute("SET ROLE scout_app_runtime");return connection;
                    }
                };
                var repo=new JdbcSwipeRepository(restricted);
                UUID alice=UUID.randomUUID(),bob=UUID.randomUUID(),target=UUID.randomUUID(),hidden=UUID.randomUUID(),noPhoto=UUID.randomUUID();
                starter(c,alice);starter(c,bob);starter(c,target);starter(c,hidden);starter(c,noPhoto);
                publish(c,alice,true,true);publish(c,target,true,true);publish(c,hidden,false,true);publish(c,noPhoto,true,false);
                assertThatThrownBy(()->c.createStatement().execute("INSERT INTO app.swipe_photo(candidate_id,photo_id,position,accessibility_label,jpeg) SELECT '"+hidden+"',photo_id,1,'Duplicate',jpeg FROM app.swipe_photo WHERE candidate_id='"+target+"'"))
                    .isInstanceOf(SQLException.class).extracting(error -> ((SQLException)error).getSQLState()).isEqualTo("23505");
                assertThatThrownBy(()->repo.candidates(UUID.randomUUID())).hasMessage("onboarding_required");
                assertThat(repo.candidates(alice)).extracting(Candidate::id).containsExactly(target);
                assertThat(repo.candidates(bob)).extracting(Candidate::id).containsExactlyInAnyOrder(alice,target);
                assertThat(repo.photo(alice,target,target)).containsExactly((byte)1,(byte)2,(byte)3);
                assertThatThrownBy(()->repo.photo(alice,hidden,hidden)).hasMessage("photo_not_found");
                assertThatThrownBy(()->repo.photo(alice,alice,alice)).hasMessage("photo_not_found");
                // Storage is consulted only after actor-scoped metadata authorization; legacy bytes still work.
                String hash="a".repeat(64),key="development/"+hash+".jpg";
                var objectReads=new java.util.concurrent.atomic.AtomicInteger();
                var stored=new JdbcSwipeRepository(restricted,new com.scout.backend.infrastructure.swipe.CachedSwipePhotoObjects((object,sha,size)->{
                    objectReads.incrementAndGet();assertThat(object).isEqualTo(key);assertThat(sha).isEqualTo(hash);
                    assertThat(size).isEqualTo(6);return new byte[]{(byte)255,(byte)216,1,2,(byte)255,(byte)217};
                }));
                assertThatThrownBy(()->c.createStatement().execute("UPDATE app.swipe_photo SET jpeg=NULL WHERE candidate_id='"+target+"'"))
                    .isInstanceOf(SQLException.class);
                c.createStatement().execute("UPDATE app.swipe_photo SET jpeg=NULL,object_key='"+key+"',object_sha256='"+hash+"',object_bytes=6 WHERE candidate_id='"+target+"'");
                assertThatThrownBy(()->stored.photo(alice,target,target)).hasMessage("storage_unavailable");
                assertThat(objectReads.get()).isZero(); // Real/private profiles are outside this development-only migration.
                c.createStatement().execute("UPDATE app.swipe_profile SET development_profile=true WHERE candidate_id='"+target+"'");
                assertThat(stored.photo(alice,target,target)).hasSize(6);
                assertThat(stored.photo(bob,target,target)).hasSize(6);
                assertThat(objectReads.get()).isEqualTo(1);
                assertThatThrownBy(()->stored.photo(UUID.randomUUID(),target,target)).hasMessage("onboarding_required");
                assertThatThrownBy(()->stored.photo(alice,hidden,target)).hasMessage("photo_not_found");
                assertThatThrownBy(()->stored.photo(target,target,target)).hasMessage("photo_not_found");
                assertThat(objectReads.get()).isEqualTo(1);
                assertThatThrownBy(()->repo.photo(alice,target,target)).hasMessage("storage_unavailable");
                c.createStatement().execute("UPDATE app.swipe_profile SET active=false WHERE candidate_id='"+target+"'");
                assertThatThrownBy(()->stored.photo(alice,target,target)).hasMessage("photo_not_found");
                assertThat(objectReads.get()).isEqualTo(1); // Warm shared bytes never bypass fresh authorization.
                c.createStatement().execute("UPDATE app.swipe_profile SET active=true WHERE candidate_id='"+target+"'");
                c.createStatement().execute("UPDATE app.swipe_photo SET jpeg=decode('010203','hex'),object_key=NULL,object_sha256=NULL,object_bytes=NULL WHERE candidate_id='"+target+"'");
                assertThatThrownBy(()->repo.submit(alice,new Command(UUID.randomUUID(),noPhoto,Decision.like))).hasMessage("candidate_unavailable");
                var like=new Command(UUID.randomUUID(),target,Decision.like);
                assertThat(repo.submit(alice,like)).isEqualTo(Receipt.saved(alice,like));
                assertThat(repo.submit(alice,like)).isEqualTo(Receipt.saved(alice,like));
                assertThat(repo.candidates(alice)).isEmpty();
                assertThat(repo.candidates(bob)).hasSize(2);
                assertThatThrownBy(()->repo.submit(alice,new Command(like.idempotencyKey(),target,Decision.pass))).hasMessage("idempotency_conflict");
                assertThatThrownBy(()->repo.submit(alice,new Command(UUID.randomUUID(),target,Decision.pass))).hasMessage("already_actioned");
                var same=new Command(UUID.randomUUID(),target,Decision.like);assertThat(repo.submit(alice,same)).isEqualTo(Receipt.saved(alice,same));
                UUID concurrentActor=UUID.randomUUID();starter(c,concurrentActor);
                var concurrent=new Command(UUID.randomUUID(),target,Decision.like);
                try(var executor=java.util.concurrent.Executors.newFixedThreadPool(2)) {
                    var gate=new java.util.concurrent.CountDownLatch(1);
                    var calls=new ArrayList<java.util.concurrent.Future<Receipt>>();
                    for(int i=0;i<2;i++) calls.add(executor.submit(()->{
                        gate.await();
                        try { return repo.submit(concurrentActor,concurrent); }
                        catch(com.scout.backend.domain.swipe.SwipeFailure retryable) {
                            assertThat(retryable.code()).isEqualTo("storage_unavailable");
                            return repo.submit(concurrentActor,concurrent);
                        }
                    }));
                    gate.countDown();
                    for(var call:calls) assertThat(call.get(10,java.util.concurrent.TimeUnit.SECONDS)).isEqualTo(Receipt.saved(concurrentActor,concurrent));
                }
                try(var rows=c.createStatement().executeQuery("SELECT count(*) FROM app.swipe_action WHERE user_id='"+concurrentActor+"'")) { rows.next();assertThat(rows.getInt(1)).isEqualTo(1); }
                c.createStatement().execute("UPDATE app.swipe_profile SET active=false WHERE candidate_id='"+target+"'");
                assertThat(repo.submit(alice,like)).isEqualTo(Receipt.saved(alice,like));
                assertThatThrownBy(()->repo.submit(bob,new Command(UUID.randomUUID(),target,Decision.pass))).hasMessage("candidate_unavailable");
                assertThatThrownBy(()->repo.photo(alice,target,target)).hasMessage("photo_not_found");
                assertThatThrownBy(()->repo.submit(alice,new Command(UUID.randomUUID(),hidden,Decision.like))).hasMessage("candidate_unavailable");
                // Failure after action insert must roll back both action and receipt.
                c.createStatement().execute("ALTER TABLE app.swipe_submission ADD CONSTRAINT forced_failure CHECK(false) NOT VALID");
                var pass=new Command(UUID.randomUUID(),alice,Decision.pass);
                assertThatThrownBy(()->repo.submit(bob,pass)).hasMessage("storage_unavailable");
                assertThat(repo.candidates(bob)).extracting(Candidate::id).containsExactly(alice);
                c.createStatement().execute("ALTER TABLE app.swipe_submission DROP CONSTRAINT forced_failure");
                assertThat(repo.submit(bob,pass)).isEqualTo(Receipt.saved(bob,pass));
                try(var runtime=restricted.getConnection()) {
                    for(String table:List.of("swipe_profile","swipe_photo","swipe_action","swipe_submission")) {
                        try(var rows=runtime.createStatement().executeQuery("SELECT count(*) FROM app."+table)){rows.next();assertThat(rows.getInt(1)).isZero();}
                    }
                    assertThatThrownBy(()->runtime.createStatement().execute("UPDATE app.swipe_profile SET published=true")).isInstanceOf(SQLException.class);
                }
            } finally {c.createStatement().execute("DROP SCHEMA app CASCADE; DROP ROLE scout_app_runtime");}
        }
    }
    private void starter(Connection c,UUID id)throws SQLException {
        try(var q=c.prepareStatement("INSERT INTO app.starter_profile(user_id,first_name,age,sport_id) VALUES (?,'Test',28,'pickleball')")){q.setObject(1,id);q.executeUpdate();}
    }
    private void publish(Connection c,UUID id,boolean published,boolean photo)throws SQLException {
        try(var q=c.prepareStatement("INSERT INTO app.swipe_profile(candidate_id,user_id,name,age,sport_id,published) VALUES (?,?,'Test',28,'pickleball',?)")){
            q.setObject(1,id);q.setObject(2,id);q.setBoolean(3,published);q.executeUpdate();
        }
        if(photo)try(var q=c.prepareStatement("INSERT INTO app.swipe_photo(candidate_id,photo_id,position,accessibility_label,jpeg) VALUES (?,?,0,'Test photo',?)")){
            q.setObject(1,id);q.setObject(2,id);q.setBytes(3,new byte[]{1,2,3});q.executeUpdate();
        }
    }
}
