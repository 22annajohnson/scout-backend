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
                for(String migration:List.of("V002__onboarding_optional_data.sql","V003__swipe.sql","V004__swipe_matches.sql","V005__swipe_photo_storage.sql","V006__match_inbox.sql","V007__player_profiles.sql","V008__profile_radius.sql","V009__discovery_exclusions.sql","V010__published_week.sql"))c.createStatement().execute(Files.readString(Path.of("db/migrations/"+migration)));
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
                repo.submit(alice,command(4,"saveLocation","{\"location\":{\"latitude\":40.78123,\"longitude\":-73.97,\"radiusMiles\":16}}"));
                var schedule=command(5,"saveAvailability","{}");var a=schedule.putObject("availability");a.put("timeZone","America/New_York");var days=a.putArray("days");for(int day=1;day<=7;day++){var d=days.addObject().put("day",day);var ranges=d.putArray("ranges");if(day==6)ranges.addObject().put("startMinute",540).put("endMinute",660).put("endsNextDay",false);}
                repo.submit(alice,schedule);assertThat(repo.read(alice).nextSection()).isEqualTo("game");assertThat(repo.read(alice).published()).isFalse();
                var publish=command(6,"publish","{}");var ready=repo.submit(alice,publish);assertThat(ready.canSwipe()).isTrue();assertThat(ready.nextSection()).isEqualTo("overview");assertThat(repo.submit(alice,publish)).isEqualTo(ready);
                // Direct runtime JSON writes cannot bypass the narrow publication function.
                String validDraft=json.writeValueAsString(ProfileValues.wire(ready.draft()));
                try(var runtime=restricted.getConnection()) {
                    try(var q=runtime.prepareStatement("SELECT set_config('scout.actor',?,false)")){q.setString(1,alice.toString());q.execute();}
                    for(String mutation:List.of("missingRangeFields","preciseLocation","adjacentRanges","reorderedDays")) {
                        ObjectNode malformed=(ObjectNode)json.readTree(validDraft);
                        if(mutation.equals("missingRangeFields"))((ArrayNode)malformed.at("/availability/days/5/ranges")).removeAll().addObject();
                        if(mutation.equals("preciseLocation"))((ObjectNode)malformed.path("location")).put("latitude",40.78123);
                        if(mutation.equals("adjacentRanges"))((ArrayNode)malformed.at("/availability/days/5/ranges")).addObject().put("startMinute",660).put("endMinute",720).put("endsNextDay",false);
                        if(mutation.equals("reorderedDays")){var reordered=(ArrayNode)malformed.at("/availability/days");var first=reordered.remove(0);reordered.add(first);}
                        try(var q=runtime.prepareStatement("UPDATE app.player_profile_draft SET draft=?::jsonb WHERE user_id=?")){q.setString(1,json.writeValueAsString(malformed));q.setObject(2,alice);q.executeUpdate();}
                        assertThatThrownBy(()->runtime.createStatement().execute("SELECT app.publish_player_profile()")).as(mutation).isInstanceOf(SQLException.class);
                    }
                    try(var q=runtime.prepareStatement("UPDATE app.player_profile_draft SET draft=?::jsonb WHERE user_id=?")){q.setString(1,validDraft);q.setObject(2,alice);q.executeUpdate();}
                }
                repo.submit(alice,command(7,"savePhotosBio","{\"photoIds\":[],\"bio\":\"\"}"));
                var restored=new JdbcProfileRepository(restricted).read(alice);assertThat(restored.canSwipe()).isTrue();assertThat(restored.draft().complete()).isFalse();assertThat(repo.photo(alice,photoId)).containsExactly(1,2,3);
                try(var r=c.createStatement().executeQuery("SELECT introduction FROM app.swipe_profile")){r.next();assertThat(r.getString(1)).isEqualTo("Friendly games");}
                // Production discovery uses the same published state and gates new actions inside its transaction.
                UUID far=UUID.randomUUID(),hidden=UUID.randomUUID();
                publishSample(c,alice,bob,40.79,-73.97,true);publishSample(c,alice,far,34.05,-118.24,true);publishSample(c,alice,hidden,40.78,-73.97,false);
                var discovery=new com.scout.backend.infrastructure.profile.ProfileDiscovery(java.time.Clock.fixed(java.time.Instant.parse("2026-12-12T12:00:00Z"),java.time.ZoneOffset.UTC));
                var swipe=new com.scout.backend.infrastructure.swipe.JdbcSwipeRepository(restricted,com.scout.backend.infrastructure.swipe.SwipePhotoObjects.unavailable(),discovery);
                var candidates=swipe.candidates(alice);assertThat(candidates).hasSize(1);assertThat(candidates.getFirst().name()).isEqualTo("Sample");assertThat(candidates.getFirst().details().distanceMiles()).isBetween(0.68,0.70);
                assertThat(candidates.getFirst().details().weekVisible()).isFalse();
                var disclosed = command(1,"publish","{}");
                repo.submit(bob,disclosed,true);
                assertThatThrownBy(() -> repo.submit(bob,disclosed)).hasMessage("idempotency_conflict");
                assertThat(swipe.candidates(alice).getFirst().details().weekVisible()).isTrue();
                repo.submit(bob,command(2,"saveRadius","{\"radiusMiles\":20}"));
                repo.submit(bob,command(3,"saveResume","{\"section\":\"overview\"}"));
                assertThat(swipe.candidates(alice).getFirst().details().weekVisible()).isTrue();
                repo.submit(bob,command(4,"publish","{}"));
                assertThat(swipe.candidates(alice).getFirst().details().weekVisible()).isFalse();
                // A move takes effect in discovery only after explicit publication.
                repo.submit(bob,command(5,"saveLocation","{\"location\":{\"latitude\":43.54,\"longitude\":-70.85,\"radiusMiles\":20}}"));
                assertThat(swipe.candidates(alice)).hasSize(1);
                repo.submit(bob,command(6,"publish","{}"));
                assertThat(swipe.candidates(alice)).isEmpty();
                assertThat(swipe.candidates(bob)).isEmpty();
                repo.submit(bob,command(7,"saveLocation","{\"location\":{\"latitude\":40.79,\"longitude\":-73.97,\"radiusMiles\":20}}"));
                repo.submit(bob,command(8,"publish","{}"));
                assertThat(swipe.candidates(alice)).hasSize(1);
                UUID peer=candidates.getFirst().id();var choice=new com.scout.backend.domain.swipe.SwipeRepository.Command(UUID.randomUUID(),peer,com.scout.backend.domain.swipe.SwipeRepository.Decision.like);
                var receipt=swipe.submit(alice,choice);assertThat(swipe.submit(alice,choice)).isEqualTo(receipt);assertThat(swipe.candidates(alice)).isEmpty();
                UUID aliceCandidate;try(var q=c.prepareStatement("SELECT candidate_id FROM app.player_profile_publication WHERE user_id=?")){q.setObject(1,alice);try(var r=q.executeQuery()){r.next();aliceCandidate=r.getObject(1,UUID.class);}}
                var mutual=swipe.submit(bob,new com.scout.backend.domain.swipe.SwipeRepository.Command(UUID.randomUUID(),aliceCandidate,com.scout.backend.domain.swipe.SwipeRepository.Decision.like));assertThat(mutual.matchStatus()).isEqualTo("matched");assertThat(mutual.matchId()).isNotNull();
                try(var runtime=restricted.getConnection()) {
                    try(var r=runtime.createStatement().executeQuery("SELECT count(*) FROM app.player_profile_draft")){r.next();assertThat(r.getInt(1)).isZero();}
                    assertThatThrownBy(()->runtime.createStatement().execute("SELECT app.publish_player_profile()")).isInstanceOf(SQLException.class);
                    assertThatThrownBy(()->runtime.createStatement().execute("UPDATE app.swipe_profile SET development_profile=true")).isInstanceOf(SQLException.class);
                }
            }finally{c.createStatement().execute("DROP SCHEMA app CASCADE; DROP ROLE scout_app_runtime");}
        }
    }
    private void publishSample(Connection c,UUID source,UUID actor,double lat,double lon,boolean active)throws Exception {
        ObjectNode draft;
        try(var q=c.prepareStatement("SELECT snapshot::text FROM app.player_profile_publication WHERE user_id=?")){q.setObject(1,source);try(var r=q.executeQuery()){r.next();draft=(ObjectNode)json.readTree(r.getString(1));}}
        UUID photo=UUID.randomUUID();draft.put("firstName","Sample");draft.putArray("photoIds").add(photo.toString());((ObjectNode)draft.path("location")).put("latitude",lat).put("longitude",lon);
        try(var q=c.prepareStatement("INSERT INTO app.onboarding_draft(user_id,revision,current_step,reached_step,first_name,age,sport_id,completed_at) VALUES(?,1,5,5,'Sample',28,'pickleball',CURRENT_TIMESTAMP) ON CONFLICT DO NOTHING; INSERT INTO app.starter_profile(user_id,first_name,age,sport_id) VALUES(?,'Sample',28,'pickleball') ON CONFLICT DO NOTHING")){q.setObject(1,actor);q.setObject(2,actor);q.execute();}
        try(var q=c.prepareStatement("INSERT INTO app.player_profile_photo(photo_id,user_id,jpeg) VALUES(?,?,?)")){q.setObject(1,photo);q.setObject(2,actor);q.setBytes(3,new byte[]{1,2,3});q.executeUpdate();}
        try(var q=c.prepareStatement("INSERT INTO app.player_profile_draft(user_id,revision,draft,resume_section) VALUES(?,1,?::jsonb,'overview')")){q.setObject(1,actor);q.setString(2,json.writeValueAsString(draft));q.executeUpdate();}
        try(var q=c.prepareStatement("SELECT set_config('scout.actor',?,false)")){q.setString(1,actor.toString());q.execute();}c.createStatement().execute("SELECT app.publish_player_profile()");c.createStatement().execute("SELECT set_config('scout.actor','',false)");
        try(var q=c.prepareStatement("UPDATE app.swipe_profile SET active=? WHERE user_id=?")){q.setBoolean(1,active);q.setObject(2,actor);q.executeUpdate();}
    }

}
