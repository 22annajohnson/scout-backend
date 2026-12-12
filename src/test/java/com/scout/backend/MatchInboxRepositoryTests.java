package com.scout.backend;

import com.scout.backend.domain.swipe.*;
import com.scout.backend.domain.swipe.SwipeRepository.*;
import com.scout.backend.infrastructure.swipe.*;
import java.nio.file.*;
import java.sql.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.datasource.*;
import static org.assertj.core.api.Assertions.*;

@EnabledIfEnvironmentVariable(named="TEST_POSTGRES",matches="true")
class MatchInboxRepositoryTests {
    @Test void durableParticipantsQuietBackfillAcknowledgmentsAndPagination()throws Exception{
        String url=System.getenv("DATABASE_URL");
        assertThat(url).matches("jdbc:postgresql://(localhost|127\\.0\\.0\\.1):[0-9]+/scout_test");
        var admin=new DriverManagerDataSource(url,System.getenv("DATABASE_USERNAME"),System.getenv("DATABASE_PASSWORD"));
        try(var c=admin.getConnection()){
            c.createStatement().execute(Files.readString(Path.of("db/migrations/V001__onboarding.sql")));
            try{
                for(String migration:List.of("V002__onboarding_optional_data.sql","V003__swipe.sql","V004__swipe_matches.sql","V005__swipe_photo_storage.sql"))
                    c.createStatement().execute(Files.readString(Path.of("db/migrations/"+migration)));
                var restricted=new DelegatingDataSource(admin){@Override public Connection getConnection()throws SQLException{
                    var connection=super.getConnection();connection.createStatement().execute("SET ROLE scout_app_runtime");return connection;
                }};
                var swipe=new JdbcSwipeRepository(restricted);var inbox=new JdbcMatchInboxRepository(restricted,swipe);
                UUID alice=UUID.randomUUID(),bob=UUID.randomUUID(),carol=UUID.randomUUID();
                for(UUID id:List.of(alice,bob,carol))publish(c,id);
                swipe.submit(alice,new Command(UUID.randomUUID(),bob,Decision.like));
                UUID old=swipe.submit(bob,new Command(UUID.randomUUID(),alice,Decision.like)).matchId();
                c.createStatement().execute(Files.readString(Path.of("db/migrations/V006__match_inbox.sql")));
                assertThat(inbox.detail(alice,old).unread()).isFalse();
                assertThat(inbox.detail(bob,old).celebrationPending()).isFalse();
                assertThat(inbox.page(alice,null,false).notifications()).isEmpty();
                var early=new Command(UUID.randomUUID(),carol,Decision.like);
                swipe.submit(alice,early);
                var completing=new Command(UUID.randomUUID(),alice,Decision.like);
                var receipt=swipe.submit(carol,completing);UUID match=receipt.matchId();
                assertThat(swipe.submit(carol,completing)).isEqualTo(receipt);
                assertThat(swipe.submit(alice,new Command(UUID.randomUUID(),carol,Decision.like)).matchId()).isNull();
                var a=inbox.detail(alice,match);var b=inbox.detail(carol,match);
                assertThat(a.unread()).isTrue();assertThat(a.bannerPending()).isTrue();assertThat(a.celebrationPending()).isFalse();
                assertThat(b.unread()).isTrue();assertThat(b.bannerPending()).isFalse();assertThat(b.celebrationPending()).isTrue();
                assertThat(inbox.page(alice,null,false).notifications()).extracting(MatchInboxRepository.Event::eventId).containsExactly(a.eventId());
                assertThat(inbox.detail(alice,match)).isEqualTo(a); // Pure reads never consume delivery.
                assertThatThrownBy(()->inbox.detail(bob,match)).hasMessage("match_not_found");
                assertThatThrownBy(()->inbox.acknowledge(bob,a.eventId(),MatchInboxRepository.Ack.banner)).hasMessage("match_not_found");
                assertThatThrownBy(()->inbox.page(bob,a.eventId(),false)).hasMessage("invalid_input");
                assertThatThrownBy(()->inbox.photo(bob,match,carol)).hasMessage("match_not_found");
                assertThatThrownBy(()->inbox.photo(alice,match,bob)).hasMessage("photo_not_found");
                c.createStatement().execute("UPDATE app.swipe_profile SET published=false WHERE candidate_id='"+alice+"'");
                assertThat(inbox.photo(alice,match,carol)).containsExactly((byte)1,(byte)2,(byte)3); // Actor publication is irrelevant.
                assertThat(inbox.detail(carol,match).available()).isFalse();
                assertThat(inbox.detail(carol,match).name()).isNull();
                assertThat(inbox.detail(carol,match).photoId()).isNull();
                assertThatThrownBy(()->inbox.photo(carol,match,alice)).hasMessage("photo_not_found");
                c.createStatement().execute("UPDATE app.swipe_profile SET published=true WHERE candidate_id='"+alice+"'");
                inbox.acknowledge(alice,a.eventId(),MatchInboxRepository.Ack.banner);
                inbox.acknowledge(alice,a.eventId(),MatchInboxRepository.Ack.banner);
                assertThat(inbox.detail(alice,match).bannerPending()).isFalse();assertThat(inbox.detail(alice,match).unread()).isTrue();
                inbox.acknowledge(alice,a.eventId(),MatchInboxRepository.Ack.inbox);
                inbox.acknowledge(carol,b.eventId(),MatchInboxRepository.Ack.celebration);
                assertThat(inbox.detail(alice,match).unread()).isFalse();assertThat(inbox.detail(carol,match).celebrationPending()).isFalse();
                try(var runtime=restricted.getConnection()){
                    runtime.createStatement().execute("SELECT set_config('scout.actor','"+alice+"',false)");
                    assertThatThrownBy(()->runtime.createStatement().execute("UPDATE app.match_event SET banner_seen_at=NULL WHERE event_id='"+a.eventId()+"'"))
                        .isInstanceOf(SQLException.class);
                    assertThatThrownBy(()->runtime.createStatement().execute("UPDATE app.match_event SET delivery='earlier'"))
                        .isInstanceOf(SQLException.class);
                    assertThatThrownBy(()->runtime.createStatement().execute("INSERT INTO app.match_event(event_id) VALUES(gen_random_uuid())"))
                        .isInstanceOf(SQLException.class);
                }
                // Many earlier-liker events exercise stable cursor pagination and independent banner draining.
                for(int i=0;i<21;i++){
                    UUID peer=UUID.randomUUID();publish(c,peer);
                    swipe.submit(alice,new Command(UUID.randomUUID(),peer,Decision.like));
                    swipe.submit(peer,new Command(UUID.randomUUID(),alice,Decision.like));
                }
                var first=inbox.page(alice,null,false);assertThat(first.events()).hasSize(20);assertThat(first.notifications()).hasSize(5);assertThat(first.nextCursor()).isNotNull();
                var next=inbox.page(alice,first.nextCursor(),false);assertThat(next.events()).hasSize(3);assertThat(next.nextCursor()).isNull();
                assertThat(next.events()).noneMatch(first.events()::contains);
                assertThat(next.notifications()).isEqualTo(first.notifications());
                var focused=inbox.page(alice,null,a.eventId(),false);
                assertThat(focused.events().get(0).eventId()).isEqualTo(a.eventId());
                assertThat(focused.notifications()).isEqualTo(first.notifications());
                assertThatThrownBy(()->inbox.page(bob,null,a.eventId(),false)).hasMessage("match_not_found");
                assertThatThrownBy(()->inbox.page(alice,a.eventId(),a.eventId(),false)).hasMessage("invalid_input");
                for(var event:first.notifications())inbox.acknowledge(alice,event.eventId(),MatchInboxRepository.Ack.banner);
                assertThat(inbox.page(alice,null,false).notifications()).hasSize(5).noneMatch(first.notifications()::contains);
                // Event failure rolls back the match and the completing like, allowing an honest retry.
                UUID peer=UUID.randomUUID();publish(c,peer);swipe.submit(alice,new Command(UUID.randomUUID(),peer,Decision.like));
                c.createStatement().execute("ALTER TABLE app.match_event ADD CONSTRAINT fail_event CHECK(false) NOT VALID");
                var command=new Command(UUID.randomUUID(),alice,Decision.like);
                assertThatThrownBy(()->swipe.submit(peer,command)).hasMessage("storage_unavailable");
                assertThat(inbox.page(peer,null,false).events()).isEmpty();
                c.createStatement().execute("ALTER TABLE app.match_event DROP CONSTRAINT fail_event");
                assertThat(swipe.submit(peer,command).matchId()).isNotNull();
            }finally{c.createStatement().execute("DROP SCHEMA app CASCADE; DROP ROLE scout_app_runtime");}
        }
    }
    private void publish(Connection c,UUID id)throws SQLException{
        try(var q=c.prepareStatement("INSERT INTO app.starter_profile(user_id,first_name,age,sport_id)VALUES(?,'Test',28,'pickleball')")){q.setObject(1,id);q.executeUpdate();}
        try(var q=c.prepareStatement("INSERT INTO app.swipe_profile(candidate_id,user_id,name,age,sport_id,published)VALUES(?,?,'Test',28,'pickleball',true)")){q.setObject(1,id);q.setObject(2,id);q.executeUpdate();}
        try(var q=c.prepareStatement("INSERT INTO app.swipe_photo(candidate_id,photo_id,position,accessibility_label,jpeg)VALUES(?,?,0,'Test',?)")){q.setObject(1,id);q.setObject(2,id);q.setBytes(3,new byte[]{1,2,3});q.executeUpdate();}
    }
}
