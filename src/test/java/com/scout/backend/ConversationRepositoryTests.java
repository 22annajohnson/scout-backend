package com.scout.backend;

import com.scout.backend.infrastructure.swipe.JdbcConversationRepository;
import com.scout.backend.infrastructure.swipe.JdbcConversationRepository.Message;
import java.nio.file.*;
import java.sql.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import static org.assertj.core.api.Assertions.*;

@EnabledIfEnvironmentVariable(named="TEST_POSTGRES",matches="true")
class ConversationRepositoryTests {
    @Test void matchedTextHistoryAndRevocation() throws Exception {
        String url = System.getenv("DATABASE_URL");
        assertThat(url).matches("jdbc:postgresql://(localhost|127[.]0[.]0[.]1):[0-9]+/scout_test");
        var admin = new DriverManagerDataSource(url,System.getenv("DATABASE_USERNAME"),System.getenv("DATABASE_PASSWORD"));
        var chat = new JdbcConversationRepository(admin);
        try (var c = admin.getConnection(); var sql = c.createStatement()) {
            sql.execute("CREATE SCHEMA realtime");
            var paths = Path.of("db/migrations");
            sql.execute(Files.readString(paths.resolve("V001__onboarding.sql")));
            try (var files = Files.list(paths)) {
                for (var file : files.sorted().filter(f -> f.getFileName().toString().matches("V0(0[2-9]|1[01245])__.*sql")).toList())
                    sql.execute(Files.readString(file));
                UUID a = UUID.randomUUID(), b = UUID.randomUUID(), other = UUID.randomUUID();
                for (var user : List.of(a,b,other)) publish(sql,user);
                UUID match = UUID.randomUUID(), key = UUID.randomUUID();
                denied(chat,a,match,key);
                sql.execute("SELECT set_config('scout.actor','"+b+"',false)");
                sql.execute("INSERT INTO app.swipe_match(match_id,user_low,user_high) VALUES ('"+match+
                    "',least('"+a+"'::uuid,'"+b+"'::uuid),greatest('"+a+"'::uuid,'"+b+"'::uuid))");
                assertThat(chat.history(a,match,null).messages()).isEmpty();
                denied(chat,other,match,key);
                for (String text : List.of("  ","\n","a".repeat(2001)))
                    assertThatThrownBy(() -> chat.send(a,match,key,text)).hasMessage("invalid_input");
                try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
                    var start = new CountDownLatch(1);
                    Callable<Message> send = () -> { start.await(); return chat.send(a,match,key,"Thursday?"); };
                    var first = executor.submit(send);
                    var retry = executor.submit(send);
                    start.countDown();
                    assertThat(first.get()).isEqualTo(retry.get());
                }
                assertThatThrownBy(() -> chat.send(a,match,key,"Changed")).hasMessage("idempotency_conflict");
                assertThat(chat.history(b,match,null).messages()).singleElement().satisfies(m -> {
                    assertThat(m.fromMe()).isFalse();
                    assertThat(m.text()).isEqualTo("Thursday?");
                });
                var inbox=new com.scout.backend.infrastructure.swipe.JdbcMatchInboxRepository(admin,null);
                var preview=inbox.messages(b,null,null).previews().get(match);
                assertThat(preview.text()).isEqualTo("Thursday?");
                assertThat(preview.unread()).isTrue();
                assertThat(inbox.messages(a,null,null).previews().get(match).unread()).isFalse();
                assertThat(inbox.messages(other,null,null).previews()).isEmpty();
                assertThat(chat.send(b,match,key,"After 6 works").sequence()).isEqualTo(2);
                assertThat(chat.read(a,match,2)).isEqualTo(2);
                assertThat(inbox.messages(a,null,null).previews().get(match).unread()).isFalse();
                assertThat(chat.read(a,match,1)).isEqualTo(2);
                assertThat(chat.history(b,match,null).readThrough()).isZero();
                assertThatThrownBy(() -> chat.read(b,match,3)).hasMessage("invalid_input");
                for (int i=0;i<30;i++) chat.send(a,match,UUID.randomUUID(),"Message "+i);
                var page = chat.history(a,match,null);
                assertThat(page.messages()).hasSize(30).extracting(Message::sequence).isSorted().doesNotHaveDuplicates();
                assertThat(page.nextBefore()).isEqualTo(3);
                var previous = chat.history(a,match,page.nextBefore());
                assertThat(previous.messages()).extracting(Message::sequence).containsExactly(1L,2L);
                assertThat(previous.nextBefore()).isNull();
                assertThat(page.readThrough()).isEqualTo(2);
                // Exercise the database policies independently of repository preflight.
                try (var runtime = admin.getConnection(); var direct = runtime.createStatement()) {
                    direct.execute("SET ROLE scout_app_runtime");
                    direct.execute("SELECT set_config('scout.actor','"+other+"',false)");
                    try (var rows = direct.executeQuery("SELECT 1 FROM app.match_message")) {
                        assertThat(rows.next()).isFalse();
                    }
                    assertThatThrownBy(() -> direct.execute("INSERT INTO app.match_message(match_id,position,client_message_id,body) VALUES ('"+
                        match+"',33,gen_random_uuid(),'Forbidden')")).isInstanceOf(SQLException.class)
                        .hasMessageContaining("row-level security");
                    direct.execute("SELECT set_config('scout.actor','"+b+"',false)");
                    try (var rows = direct.executeQuery("SELECT 1 FROM app.message_read_position")) {
                        assertThat(rows.next()).isFalse();
                    }
                    assertThatThrownBy(() -> direct.execute("UPDATE app.match_message SET body='Changed'"))
                        .isInstanceOf(SQLException.class).hasMessageContaining("permission denied");
                }
                sql.execute("""
                    CREATE TABLE realtime.sent(payload jsonb,event text,topic text,private boolean);
                    CREATE FUNCTION realtime.send(jsonb,text,text,boolean) RETURNS void LANGUAGE sql AS $$
                        INSERT INTO realtime.sent VALUES ($1,$2,$3,$4)
                    $$;
                    """);
                var games=new com.scout.backend.infrastructure.swipe.JdbcGameRepository(admin);
                var start=java.time.Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MINUTES).plusSeconds(86400);
                var proposal=games.propose(a,match,key,start,60,"Court 1");
                try(var signals=sql.executeQuery("""
                    SELECT topic FROM realtime.sent WHERE private AND event='messages_changed' AND payload='{"version":1}'::jsonb
                    """)){
                    var topics=new ArrayList<String>();
                    while(signals.next())topics.add(signals.getString(1));
                    assertThat(topics).containsExactlyInAnyOrder("scout:messages:"+a,"scout:messages:"+b);
                }
                assertThat(games.propose(a,match,key,start,60,"Court 1")).isEqualTo(proposal);
                assertThatThrownBy(()->games.propose(a,match,key,start,60,"Court 2")).hasMessage("idempotency_conflict");
                assertThatThrownBy(()->games.respond(a,match,key,true)).hasMessage("match_not_found");
                assertThatThrownBy(()->games.schedule(other,match,start,60)).hasMessage("match_not_found");
                assertThat(games.schedule(b,match,start,60).free()).isTrue();
                assertThat(inbox.messages(b,null,null).invites()).singleElement().satisfies(
                    invite->assertThat(invite.gameId()).isEqualTo(key));
                assertThat(inbox.messages(a,null,null).invites()).isEmpty();
                assertThat(inbox.messages(other,null,null).invites()).isEmpty();
                UUID second=UUID.randomUUID(), another=UUID.randomUUID();
                sql.execute("SELECT set_config('scout.actor','"+a+"',false)");
                sql.execute("INSERT INTO app.swipe_match(match_id,user_low,user_high) VALUES ('"+second+
                    "',least('"+a+"'::uuid,'"+other+"'::uuid),greatest('"+a+"'::uuid,'"+other+"'::uuid))");
                games.propose(other,second,another,start.plusSeconds(1800),30,"Court 2");
                assertThat(games.respond(b,match,key,true).status()).isEqualTo("confirmed");
                assertThat(games.respond(b,match,key,true).status()).isEqualTo("confirmed");
                assertThatThrownBy(()->games.respond(b,match,key,false)).hasMessage("game_closed");
                assertThat(games.schedule(a,match,null,null).games()).singleElement().satisfies(
                    game->assertThat(game.status()).isEqualTo("confirmed"));
                var ordered=inbox.messages(a,null,null).events();
                assertThat(ordered).extracting(e->e.matchId()).containsExactly(match,second);
                assertThat(inbox.messages(a,ordered.getFirst().eventId(),null).events()).containsExactly(ordered.getLast());
                assertThat(inbox.messages(a,null,ordered.getLast().eventId()).events()).containsExactly(ordered.getLast());
                chat.send(other,second,UUID.randomUUID(),"Later message");
                assertThat(inbox.messages(a,null,null).events()).extracting(e->e.matchId()).containsExactly(second,match);
                chat.send(a,match,UUID.randomUUID(),"Reply");
                assertThat(inbox.messages(a,null,null).events()).extracting(e->e.matchId()).containsExactly(match,second);
                assertThat(games.respond(b,match,key,true).respondedAt()).isAfterOrEqualTo(proposal.createdAt());
                assertThat(inbox.messages(b,null,null).invites()).isEmpty();
                assertThat(games.schedule(other,second,start,60,true).busy())
                    .contains(start.toString(),start.plusSeconds(2700).toString())
                    .doesNotContain(start.plusSeconds(3600).toString());
                assertThat(games.schedule(other,second,start,60).free()).isFalse();
                assertThat(games.schedule(other,second,start.plusSeconds(3600),60).free()).isTrue();
                assertThatThrownBy(()->games.respond(a,second,another,true)).hasMessage("game_busy");
                assertThat(games.respond(a,second,another,false).status()).isEqualTo("declined");
                try(var runtime=admin.getConnection();var direct=runtime.createStatement()){
                    direct.execute("SET ROLE scout_app_runtime");
                    direct.execute("SELECT set_config('scout.actor','"+other+"',false)");
                    assertThatThrownBy(()->direct.execute("SELECT * FROM app.game_slot")).hasMessageContaining("permission denied");
                    try(var rows=direct.executeQuery("SELECT court FROM app.singles_game WHERE match_id='"+match+"'")){
                        assertThat(rows.next()).isFalse();
                    }
                }
                var tomorrow=start.plusSeconds(86400);
                var x=UUID.randomUUID(); var y=UUID.randomUUID();
                games.propose(a,match,x,tomorrow,60,"North");
                games.propose(a,second,y,tomorrow,60,"South");
                try(var executor=Executors.newVirtualThreadPerTaskExecutor()){
                    var barrier=new CyclicBarrier(2);
                    var one=executor.submit(()->accept(games,b,match,x,barrier));
                    var two=executor.submit(()->accept(games,other,second,y,barrier));
                    assertThat(List.of(one.get(),two.get())).containsExactlyInAnyOrder("confirmed","game_busy");
                }
                var conflict=UUID.randomUUID();
                var later=start.plusSeconds(7200);
                games.propose(a,match,conflict,later,60,"East",key);
                var occupied=UUID.randomUUID();
                games.propose(other,second,occupied,later,60,"North");
                games.respond(a,second,occupied,true);
                assertThatThrownBy(()->games.respond(b,match,conflict,true)).hasMessage("game_busy");
                assertThat(games.schedule(b,match,start,60).free()).isFalse();
                games.respond(b,match,conflict,false);
                var replacement=UUID.randomUUID();
                var shifted=start.plusSeconds(900);
                assertThat(games.schedule(a,match,shifted,60,true,key).free()).isTrue();
                games.propose(a,match,replacement,shifted,60,"West",key);
                assertThat(games.schedule(b,match,start,30).free()).isFalse();
                assertThatThrownBy(()->games.cancel(other,match,key)).hasMessage("match_not_found");
                assertThatThrownBy(()->games.respond(a,match,replacement,true)).hasMessage("match_not_found");
                games.respond(b,match,replacement,false);
                assertThat(games.schedule(b,match,start,30).free()).isFalse();
                var redo=UUID.randomUUID();
                games.propose(b,match,redo,shifted,60,"West",key);
                assertThatThrownBy(()->games.propose(a,match,UUID.randomUUID(),shifted,60,"East",key)).hasMessage("game_closed");
                assertThat(games.respond(a,match,redo,true).status()).isEqualTo("confirmed");
                assertThat(games.respond(a,match,redo,true).replacesGameId()).isEqualTo(key);
                assertThat(games.schedule(a,match,start.minusSeconds(900),30).free()).isTrue();
                var change=UUID.randomUUID();
                games.propose(a,match,change,start,60,"West",redo);
                // Newer proposals must not push a just-cancelled booking out of the response.
                for(int i=0;i<30;i++)games.propose(a,match,UUID.randomUUID(),start.plusSeconds(604800),30,"Park");
                assertThat(games.cancel(b,match,redo).status()).isEqualTo("cancelled");
                assertThat(games.cancel(b,match,redo).status()).isEqualTo("cancelled");
                assertThat(games.schedule(a,match,null,null).games()).hasSize(30)
                    .anyMatch(g->g.gameId().equals(redo) && g.status().equals("cancelled"))
                    .anyMatch(g->g.gameId().equals(change) && g.status().equals("cancelled"));
                assertThatThrownBy(()->games.respond(b,match,change,true)).hasMessage("game_closed");
                assertThat(games.schedule(a,match,start,90).free()).isTrue();
                for (String reason : List.of("block","unmatch")) {
                    sql.execute("INSERT INTO app.discovery_exclusion VALUES ('"+a+"','"+b+"','"+reason+"')");
                    denied(chat,a,match,key);
                    denied(chat,b,match,key);
                    assertThatThrownBy(()->games.schedule(b,match,start,60)).hasMessage("match_not_found");
                    sql.execute("DELETE FROM app.discovery_exclusion");
                }
                sql.execute("UPDATE app.swipe_profile SET active=false WHERE user_id='"+a+"'");
                denied(chat,a,match,key);
                denied(chat,b,match,key);
            } finally {
                sql.execute("ROLLBACK; DROP SCHEMA IF EXISTS realtime CASCADE; DROP SCHEMA app CASCADE; DROP ROLE scout_app_runtime");
            }
        }
    }

    private String accept(com.scout.backend.infrastructure.swipe.JdbcGameRepository games,
                          UUID actor,UUID match,UUID game,CyclicBarrier barrier)throws Exception{
        barrier.await(5,TimeUnit.SECONDS);
        try{return games.respond(actor,match,game,true).status();}
        catch(com.scout.backend.domain.swipe.SwipeFailure failure){return failure.code();}
    }

    private void denied(JdbcConversationRepository chat, UUID user, UUID match, UUID key) {
        assertThatThrownBy(() -> chat.history(user,match,null)).hasMessage("match_not_found");
        assertThatThrownBy(() -> chat.send(user,match,key,"Thursday?")).hasMessage("match_not_found");
        assertThatThrownBy(() -> chat.read(user,match,1)).hasMessage("match_not_found");
    }

    private void publish(Statement sql, UUID id) throws SQLException {
        sql.execute("INSERT INTO app.starter_profile(user_id,first_name,age,sport_id) VALUES ('"+id+"','Test',28,'pickleball')");
        sql.execute("INSERT INTO app.swipe_profile(candidate_id,user_id,name,age,sport_id,published,profile_data) VALUES ('"+
            id+"','"+id+"','Test',28,'pickleball',true,'{}')");
        sql.execute("INSERT INTO app.player_profile_publication(user_id,candidate_id,revision,snapshot) VALUES ('"+
            id+"','"+id+"',1,'{}')");
    }
}
