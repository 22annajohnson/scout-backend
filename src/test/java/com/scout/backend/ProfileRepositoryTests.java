package com.scout.backend;
import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.*;
import com.scout.backend.domain.profile.*;
import com.scout.backend.infrastructure.profile.JdbcProfileRepository;
import java.nio.file.*;
import java.sql.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.datasource.*;
import static org.assertj.core.api.Assertions.*;

@EnabledIfEnvironmentVariable(named="TEST_POSTGRES",matches="true")
class ProfileRepositoryTests {
    private final ObjectMapper json=new ObjectMapper();
    private ObjectNode command(long revision,String operation,String body)throws Exception {
        var node=(ObjectNode)json.readTree(body);node.put("idempotencyKey",UUID.randomUUID().toString()).put("expectedRevision",revision).put("operation",operation);return node;
    }
    @Test void privateDraftPublicationReplayOwnershipAndResume()throws Exception {
        String url=System.getenv("DATABASE_URL");assertThat(url).matches("jdbc:postgresql://(localhost|127\\.0\\.0\\.1):[0-9]+/scout_test");
        var admin=new DriverManagerDataSource(url,System.getenv("DATABASE_USERNAME"),System.getenv("DATABASE_PASSWORD"));
        try(var c=admin.getConnection()) {
            c.createStatement().execute(Files.readString(Path.of("db/migrations/V001__onboarding.sql")));
            try {
                for(String migration:List.of("V002__onboarding_optional_data.sql","V003__swipe.sql","V004__swipe_matches.sql","V005__swipe_photo_storage.sql","V006__match_inbox.sql","V007__player_profiles.sql"))c.createStatement().execute(Files.readString(Path.of("db/migrations/"+migration)));
                var restricted=new DelegatingDataSource(admin){@Override public Connection getConnection()throws SQLException{var v=super.getConnection();v.createStatement().execute("SET ROLE scout_app_runtime");return v;}};
                var repo=new JdbcProfileRepository(restricted);UUID alice=UUID.randomUUID(),bob=UUID.randomUUID();
                assertThat(repo.read(alice).onboardingCompleted()).isFalse();
                for(UUID actor:List.of(alice,bob)) {
                    try(var q=c.prepareStatement("INSERT INTO app.onboarding_draft(user_id,revision,current_step,reached_step,first_name,age,sport_id,completed_at) VALUES(?,1,5,5,'Alex',28,'pickleball',CURRENT_TIMESTAMP); INSERT INTO app.starter_profile(user_id,first_name,age,sport_id) VALUES(?,'Alex',28,'pickleball')")){q.setObject(1,actor);q.setObject(2,actor);q.execute();}
                }
                assertThat(repo.read(alice).revision()).isZero();assertThat(repo.read(alice).nextSection()).isEqualTo("photosBio");
                var resume=command(0,"saveResume","{\"section\":\"game\"}");assertThat(repo.submit(alice,resume).nextSection()).isEqualTo("game");
                assertThat(repo.submit(alice,resume).revision()).isEqualTo(1);
                var changed=resume.deepCopy().put("section","basics");assertThatThrownBy(()->repo.submit(alice,changed)).hasMessage("idempotency_conflict");
                var stale=command(0,"saveResume","{\"section\":\"game\"}");assertThatThrownBy(()->repo.submit(alice,stale)).hasMessage("revision_conflict");
                var premature=command(1,"publish","{}");assertThatThrownBy(()->repo.submit(alice,premature)).hasMessage("profile_required");
                UUID upload=UUID.randomUUID();var photo=repo.upload(alice,upload,1,null,new byte[]{1,2,3});UUID photoId=photo.draft().photoIds().getFirst();
                assertThat(repo.upload(alice,upload,1,null,new byte[]{1,2,3})).isEqualTo(photo);
                assertThatThrownBy(()->repo.photo(bob,photoId)).hasMessage("photo_not_found");
                var steal=command(0,"savePhotosBio","{\"photoIds\":[\""+photoId+"\"],\"bio\":\"Hi\"}");assertThatThrownBy(()->repo.submit(bob,steal)).hasMessage("photo_not_found");assertThat(repo.read(bob).revision()).isZero();
                repo.submit(alice,command(2,"savePhotosBio","{\"photoIds\":[\""+photoId+"\"],\"bio\":\"Friendly games\"}"));
                repo.submit(alice,command(3,"saveGame","{\"skill\":\"confident\",\"intensity\":\"goodCompany\",\"intents\":[\"regularPartner\"]}"));
                repo.submit(alice,command(4,"saveLocation","{\"location\":{\"latitude\":40.78123,\"longitude\":-73.97,\"radiusKm\":25}}"));
                var schedule=command(5,"saveAvailability","{}");var a=schedule.putObject("availability");a.put("timeZone","America/New_York");var days=a.putArray("days");for(int day=1;day<=7;day++){var d=days.addObject().put("day",day);var ranges=d.putArray("ranges");if(day==6)ranges.addObject().put("startMinute",540).put("endMinute",660).put("endsNextDay",false);}
                repo.submit(alice,schedule);assertThat(repo.read(alice).nextSection()).isEqualTo("game");assertThat(repo.read(alice).published()).isFalse();
                var publish=command(6,"publish","{}");var ready=repo.submit(alice,publish);assertThat(ready.canSwipe()).isTrue();assertThat(ready.nextSection()).isEqualTo("overview");assertThat(repo.submit(alice,publish)).isEqualTo(ready);
                repo.submit(alice,command(7,"savePhotosBio","{\"photoIds\":[],\"bio\":\"\"}"));
                var restored=new JdbcProfileRepository(restricted).read(alice);assertThat(restored.canSwipe()).isTrue();assertThat(restored.draft().complete()).isFalse();assertThat(repo.photo(alice,photoId)).containsExactly(1,2,3);
                try(var r=c.createStatement().executeQuery("SELECT introduction FROM app.swipe_profile")){r.next();assertThat(r.getString(1)).isEqualTo("Friendly games");}
                try(var runtime=restricted.getConnection()) {
                    try(var r=runtime.createStatement().executeQuery("SELECT count(*) FROM app.player_profile_draft")){r.next();assertThat(r.getInt(1)).isZero();}
                    assertThatThrownBy(()->runtime.createStatement().execute("SELECT app.publish_player_profile()")).isInstanceOf(SQLException.class);
                    assertThatThrownBy(()->runtime.createStatement().execute("UPDATE app.swipe_profile SET development_profile=true")).isInstanceOf(SQLException.class);
                }
            }finally{c.createStatement().execute("DROP SCHEMA app CASCADE; DROP ROLE scout_app_runtime");}
        }
    }
}
