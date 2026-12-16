package com.scout.backend;
import com.scout.backend.infrastructure.profile.*;
import com.scout.backend.infrastructure.swipe.*;
import com.scout.backend.domain.swipe.SwipeRepository.*;
import java.nio.file.*;
import java.sql.*;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.datasource.*;
import static org.assertj.core.api.Assertions.*;

@EnabledIfEnvironmentVariable(named="TEST_POSTGRES",matches="true")
class ProfileSeedRepositoryTests {
    @Test void repeatableSeedAndFreshPublicationScenarioWithScopedReset()throws Exception {
        String url=System.getenv("DATABASE_URL");assertThat(url).matches("jdbc:postgresql://(localhost|127\\.0\\.0\\.1):[0-9]+/scout_test");
        var admin=new DriverManagerDataSource(url,System.getenv("DATABASE_USERNAME"),System.getenv("DATABASE_PASSWORD"));
        Path seed=Files.createTempFile("profile-seed", ".sql"),reset=Files.createTempFile("profile-reset", ".sql");
        try(var c=admin.getConnection()) {
            c.createStatement().execute(Files.readString(Path.of("db/migrations/V001__onboarding.sql")));
            try {
                for(String migration:List.of("V002__onboarding_optional_data.sql","V003__swipe.sql","V004__swipe_matches.sql","V005__swipe_photo_storage.sql","V006__match_inbox.sql","V007__player_profiles.sql","V008__profile_radius.sql","V009__discovery_exclusions.sql","V010__published_week.sql"))c.createStatement().execute(Files.readString(Path.of("db/migrations/"+migration)));
                assertThat(new ProcessBuilder("python3","scripts/profile_seed.py","--development-project","lrcpifrphqymisfdltue","--output",seed.toString()).redirectOutput(ProcessBuilder.Redirect.DISCARD).start().waitFor()).isZero();
                String sql=Files.readString(seed);c.createStatement().execute(sql);c.createStatement().execute(sql);
                try(var r=c.createStatement().executeQuery("SELECT count(*) FROM app.development_seed_player")){r.next();assertThat(r.getInt(1)).isEqualTo(30);}
                UUID actor=UUID.randomUUID(),photo=UUID.randomUUID();
                try(var q=c.prepareStatement("INSERT INTO app.onboarding_draft(user_id,revision,current_step,reached_step,first_name,age,sport_id,completed_at) VALUES(?,1,5,5,'Real test',28,'pickleball',CURRENT_TIMESTAMP); INSERT INTO app.starter_profile(user_id,first_name,age,sport_id,latitude,longitude) VALUES(?,'Real test',28,'pickleball',40.78,-73.97)")){q.setObject(1,actor);q.setObject(2,actor);q.execute();}
                try(var q=c.prepareStatement("INSERT INTO app.player_profile_photo(photo_id,user_id,jpeg) SELECT ?,?,jpeg FROM app.player_profile_photo LIMIT 1")){q.setObject(1,photo);q.setObject(2,actor);q.executeUpdate();}
                try(var q=c.prepareStatement("INSERT INTO app.player_profile_draft(user_id,revision,draft,resume_section) SELECT ?,1,jsonb_set(jsonb_set(draft,'{firstName}','\"Real test\"'),'{photoIds}',jsonb_build_array(?::text)),'overview' FROM app.player_profile_draft LIMIT 1")){q.setObject(1,actor);q.setString(2,photo.toString());q.executeUpdate();}
                var restricted=new DelegatingDataSource(admin){@Override public Connection getConnection()throws SQLException{var v=super.getConnection();v.createStatement().execute("SET ROLE scout_app_runtime");return v;}};
                var profiles=new JdbcProfileRepository(restricted,true);var command=new com.fasterxml.jackson.databind.ObjectMapper().createObjectNode().put("operation","publish").put("expectedRevision",1).put("idempotencyKey",UUID.randomUUID().toString());
                var before=new JdbcSwipeRepository(restricted,SwipePhotoObjects.unavailable(),new ProfileDiscovery(Clock.systemUTC(),true));
                var browsing=before.candidates(actor);assertThat(browsing).hasSize(10);
                assertThatThrownBy(()->before.submit(actor,new Command(UUID.randomUUID(),browsing.getFirst().id(),Decision.like))).hasMessage("profile_required");
                assertThat(profiles.submit(actor,command).canSwipe()).isTrue();
                var disabled=new JdbcSwipeRepository(restricted,SwipePhotoObjects.unavailable(),new ProfileDiscovery());assertThat(disabled.candidates(actor)).isEmpty();
                var enabled=new JdbcSwipeRepository(restricted,SwipePhotoObjects.unavailable(),new ProfileDiscovery(Clock.systemUTC(),true));
                var deck=enabled.candidates(actor);assertThat(deck).hasSize(10);assertThat(deck).allMatch(v->v.details()!=null&&v.details().profile().complete()&&v.details().distanceMiles()<=16);
                assertThat(deck).extracting(Candidate::id).doesNotHaveDuplicates();
                verifyRankingBeforePaging(c,actor,deck.getLast().id());
                var stale = deck.stream().filter(v -> !v.incomingLike()).findFirst().orElseThrow();
                for (String reason : List.of("block","unmatch")) for (boolean reverse : List.of(false,true)) {
                    String pair = reverse ? "user_id,?" : "?,user_id";
                    try (var insert = c.prepareStatement("INSERT INTO app.discovery_exclusion SELECT " + pair +
                            ",? FROM app.swipe_profile WHERE candidate_id=?")) {
                        insert.setObject(1,actor);
                        insert.setString(2,reason);
                        insert.setObject(3,stale.id());
                        assertThat(insert.executeUpdate()).isOne();
                    }
                    assertThat(enabled.candidates(actor)).hasSize(10).noneMatch(v -> v.id().equals(stale.id()));
                    assertThatThrownBy(() -> enabled.submit(actor,new Command(UUID.randomUUID(),stale.id(),Decision.like)))
                        .hasMessage("candidate_unavailable");
                    assertThatThrownBy(() -> enabled.photo(actor,stale.id(),stale.photos().getFirst().id()))
                        .hasMessage("photo_not_found");
                    c.createStatement().executeUpdate("DELETE FROM app.discovery_exclusion");
                }
                var contract=new com.scout.backend.presentation.swipe.SwipeContract();
                assertThat(contract.response(contract.deck(actor,deck,"real-profile-deck"),true)).contains("YOUR MATCH VIBE","vibe.title").doesNotContain("96%","MatchVibe");
                var liked=deck.stream().filter(Candidate::incomingLike).findFirst().orElseThrow();
                var choice=new Command(UUID.randomUUID(),liked.id(),Decision.like);var receipt=enabled.submit(actor,choice);assertThat(receipt.matchStatus()).isEqualTo("matched");assertThat(enabled.submit(actor,choice)).isEqualTo(receipt);
                assertThat(enabled.page(actor,0).offerExpansion()).isFalse();
                c.createStatement().executeUpdate("UPDATE app.swipe_profile SET profile_data=jsonb_set(profile_data,'{location,latitude}','41.18') WHERE development_profile AND active AND published AND candidate_id IN (SELECT candidate_id FROM app.development_seed_player WHERE scenario='nearby')");
                var empty = enabled.page(actor,0);
                assertThat(empty.candidates()).isEmpty();
                assertThat(empty.offerExpansion()).isTrue();
                assertThat(enabled.page(actor,20).candidates()).isEmpty();
                var expanded = enabled.page(actor, 40).candidates();
                assertThat(expanded).hasSize(5).noneMatch(v -> v.id().equals(liked.id()));
                var mapper = new com.fasterxml.jackson.databind.ObjectMapper();
                var edit = mapper.createObjectNode().put("operation","saveBasics").put("firstName","Private name").put("age",30).put("sportId","pickleball").put("expectedRevision",2).put("idempotencyKey",UUID.randomUUID().toString());
                profiles.submit(actor,edit);
                var radius = mapper.createObjectNode().put("operation","saveRadius").put("radiusMiles",40).put("expectedRevision",3).put("idempotencyKey",UUID.randomUUID().toString());
                var updated = profiles.submit(actor,radius);
                assertThat(updated.draft().location().radiusMiles()).isEqualTo(40);
                assertThat(updated.draft().firstName()).isEqualTo("Private name");
                assertThat(profiles.submit(actor,radius)).isEqualTo(updated);
                assertThat(enabled.page(actor,0).candidates()).isNotEmpty();
                try(var q=c.prepareStatement("SELECT snapshot->>'firstName',snapshot#>>'{location,radiusMiles}' FROM app.player_profile_publication WHERE user_id=?")){
                    q.setObject(1,actor);
                    try(var rows=q.executeQuery()){assertThat(rows.next()).isTrue();assertThat(rows.getString(1)).isEqualTo("Real test");assertThat(rows.getString(2)).isEqualTo("40");}
                }
                profiles.submit(actor,radius.deepCopy().put("idempotencyKey",UUID.randomUUID().toString()).put("expectedRevision",4).put("radiusMiles",16));
                var first = expanded.getFirst().id();
                var pass = new Command(UUID.randomUUID(),first,Decision.pass);
                assertThatThrownBy(() -> enabled.submit(actor,pass)).hasMessage("candidate_unavailable");
                assertThatThrownBy(() -> enabled.submit(actor,pass,20)).hasMessage("candidate_unavailable");
                assertThat(enabled.submit(actor,pass,40).outcome()).isEqualTo("saved");
                assertThat(enabled.page(actor,40).candidates()).hasSize(5).noneMatch(v -> v.id().equals(first));
                c.createStatement().executeUpdate("UPDATE app.swipe_profile SET active=false WHERE candidate_id='"+expanded.get(1).id()+"'");
                assertThatThrownBy(() -> enabled.submit(actor,new Command(UUID.randomUUID(),expanded.get(1).id(),Decision.like),40)).hasMessage("candidate_unavailable");
                var seen = new HashSet<UUID>();
                for (var batch = enabled.page(actor,62).candidates(); !batch.isEmpty(); batch = enabled.page(actor,62).candidates()) {
                    assertThat(batch).hasSizeLessThanOrEqualTo(5);
                    for (var card : batch) {
                        assertThat(seen.add(card.id())).isTrue();
                        enabled.submit(actor,new Command(UUID.randomUUID(),card.id(),Decision.pass),62);
                    }
                }
                assertThat(seen.size()).isGreaterThan(5);
                assertThat(enabled.page(actor,0).offerExpansion()).isFalse();
                c.createStatement().executeUpdate("UPDATE app.swipe_profile SET active=true,profile_data=snapshot FROM app.player_profile_publication b WHERE swipe_profile.candidate_id=b.candidate_id AND swipe_profile.candidate_id IN (SELECT candidate_id FROM app.development_seed_player WHERE scenario='nearby')");
                // Seed reruns preserve saved decisions/matches and never overwrite the real user's profile.
                c.createStatement().execute(sql);assertThat(enabled.candidates(actor)).noneMatch(v->v.id().equals(liked.id()));assertThat(profiles.read(actor).draft().firstName()).isEqualTo("Private name");
                assertThat(new ProcessBuilder("python3","scripts/profile_seed.py","--development-project","lrcpifrphqymisfdltue","--reset-actor",actor.toString(),"--output",reset.toString()).redirectOutput(ProcessBuilder.Redirect.DISCARD).start().waitFor()).isZero();
                c.createStatement().execute(Files.readString(reset));assertThat(enabled.candidates(actor)).anyMatch(v->v.id().equals(liked.id())&&v.incomingLike());assertThat(profiles.read(actor).draft().firstName()).isEqualTo("Private name");
            }finally{c.createStatement().execute("ROLLBACK;DROP SCHEMA app CASCADE; DROP ROLE scout_app_runtime");Files.deleteIfExists(seed);Files.deleteIfExists(reset);}
        }
    }

    private void verifyRankingBeforePaging(Connection c, UUID actor, UUID target) throws SQLException {
        c.setAutoCommit(false);
        try (var sql = c.createStatement()) {
            // Nineteen closer players have no shared hours. Only the farthest has a shared window.
            try (var update = c.prepareStatement("""
                    UPDATE app.swipe_profile SET profile_data = CASE WHEN candidate_id = ?
                        THEN jsonb_set(profile_data,'{location,latitude}','40.88')
                        ELSE jsonb_set(profile_data,'{availability,timeZone}',to_jsonb('Asia/Tokyo'::text)) END
                    WHERE candidate_id IN (SELECT candidate_id FROM app.development_seed_player WHERE scenario='nearby')
                    """)) {
                update.setObject(1,target);
                assertThat(update.executeUpdate()).isEqualTo(20);
            }
            sql.execute("SET LOCAL ROLE scout_app_runtime");
            try (var scope = c.prepareStatement("SELECT set_config('scout.actor', ?, true)")) {
                scope.setString(1,actor.toString());
                scope.execute();
            }
            var clock = Clock.fixed(Instant.parse("2026-12-16T12:00:00Z"), ZoneOffset.UTC);
            var page = new ProfileDiscovery(clock,true).candidates(c,actor);
            assertThat(page).hasSize(10);
            assertThat(page.getFirst().id()).isEqualTo(target);
            assertThat(page.getFirst().details().headline()).isEqualTo("Schedules line up");
            assertThat(page.subList(1,10)).allMatch(card ->
                card.details().distanceMiles() < page.getFirst().details().distanceMiles()
                    && card.details().overlap().isEmpty());
        } finally {
            c.rollback();
            c.setAutoCommit(true);
        }
    }
}
