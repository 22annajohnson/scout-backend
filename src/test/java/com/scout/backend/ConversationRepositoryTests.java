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
            var paths = Path.of("db/migrations");
            sql.execute(Files.readString(paths.resolve("V001__onboarding.sql")));
            try (var files = Files.list(paths)) {
                for (var file : files.sorted().filter(f -> f.getFileName().toString().matches("V0(0[2-9]|1[01])__.*sql")).toList())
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
                for (String reason : List.of("block","unmatch")) {
                    sql.execute("INSERT INTO app.discovery_exclusion VALUES ('"+a+"','"+b+"','"+reason+"')");
                    denied(chat,a,match,key);
                    denied(chat,b,match,key);
                    sql.execute("DELETE FROM app.discovery_exclusion");
                }
                sql.execute("UPDATE app.swipe_profile SET active=false WHERE user_id='"+a+"'");
                denied(chat,a,match,key);
                denied(chat,b,match,key);
            } finally {
                sql.execute("ROLLBACK; DROP SCHEMA app CASCADE; DROP ROLE scout_app_runtime");
            }
        }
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
