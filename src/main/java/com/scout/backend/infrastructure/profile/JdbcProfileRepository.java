package com.scout.backend.infrastructure.profile;

import com.scout.backend.domain.profile.*;
import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.ObjectNode;
import javax.sql.DataSource;
import java.sql.*;
import java.util.*;
import java.security.MessageDigest;
import java.nio.charset.StandardCharsets;

/** Private revisions and explicit publication share one verified-actor transaction. */
public final class JdbcProfileRepository implements ProfileRepository {
    private final DataSource source;
    private final ObjectMapper json=new ObjectMapper();
    private final boolean developmentPlayers;
    public JdbcProfileRepository(DataSource source){this(source,false);}
    public JdbcProfileRepository(DataSource source,boolean developmentPlayers){this.source=source;this.developmentPlayers=developmentPlayers;}
    @FunctionalInterface private interface Work<T>{T run(Connection c)throws Exception;}
    private <T>T transaction(UUID actor,Work<T> work) {
        try(var c=source.getConnection()) {
            c.setAutoCommit(false);
            try {
                c.createStatement().execute("SET LOCAL ROLE scout_app_runtime");
                try(var q=c.prepareStatement("SELECT set_config('scout.actor',?,true)")){q.setString(1,actor.toString());q.execute();}
                try(var q=c.prepareStatement("SELECT set_config('scout.development_players',?,true)")){q.setString(1,Boolean.toString(developmentPlayers));q.execute();}
                T result=work.run(c);c.commit();return result;
            }catch(Exception e){c.rollback();if(e instanceof ProfileFailure failure)throw failure;throw new ProfileFailure("storage_unavailable");}
        }catch(SQLException e){throw new ProfileFailure("storage_unavailable");}
    }
    private void lock(Connection c,UUID actor)throws SQLException {
        try(var q=c.prepareStatement("SELECT pg_advisory_xact_lock(hashtextextended(?,0))")){q.setString(1,actor.toString());q.execute();}
    }
    public State read(UUID actor){return transaction(actor,c->load(c,actor));}
    private State load(Connection c,UUID actor)throws Exception {
        ProfileDraft draft=new ProfileDraft(null,null,null,List.of(),"",null,null,Set.of(),null,null);boolean onboarded=false;
        try(var q=c.prepareStatement("SELECT s.first_name,s.age,s.sport_id,s.photo_id,s.latitude,s.longitude FROM app.starter_profile s WHERE s.user_id=?")) {
            q.setObject(1,actor);try(var r=q.executeQuery()){if(r.next()){
                onboarded=true;UUID photo=r.getObject(4,UUID.class);Double lat=(Double)r.getObject(5),lon=(Double)r.getObject(6);
                draft=new ProfileDraft(r.getString(1),r.getInt(2),r.getString(3),photo==null?List.of():List.of(photo),"",null,null,Set.of(),lat==null||lon==null?null:new ProfileDraft.Location(lat,lon,16),null);
            }}
        }
        long revision=0;String resume=draft.nextSection();
        try(var q=c.prepareStatement("SELECT revision,draft::text,resume_section FROM app.player_profile_draft WHERE user_id=?")) {
            q.setObject(1,actor);try(var r=q.executeQuery()){if(r.next()){revision=r.getLong(1);draft=ProfileValues.read(json.readTree(r.getString(2)));resume=r.getString(3);}}
        }
        boolean published=false,canSwipe=false;
        try(var q=c.prepareStatement("SELECT EXISTS(SELECT 1 FROM app.player_profile_publication WHERE user_id=?),app.profile_can_swipe()")) {
            q.setObject(1,actor);try(var r=q.executeQuery()){r.next();published=r.getBoolean(1);canSwipe=r.getBoolean(2);}
        }
        return new State(actor,revision,onboarded,published,canSwipe,resume,draft);
    }
    private ObjectNode snapshot(State state) {
        var node=json.createObjectNode();node.put("userId",state.userId().toString()).put("revision",state.revision()).put("onboardingCompleted",state.onboardingCompleted()).put("published",state.published()).put("canSwipe",state.canSwipe()).put("nextSection",state.nextSection());node.set("draft",ProfileValues.wire(state.draft()));return node;
    }
    private State snapshot(JsonNode node){return new State(UUID.fromString(node.path("userId").asText()),node.path("revision").asLong(),node.path("onboardingCompleted").asBoolean(),node.path("published").asBoolean(),node.path("canSwipe").asBoolean(),node.path("nextSection").asText(),ProfileValues.read(node.path("draft")));}
    private String hash(byte[] value)throws Exception{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value));}
    private JsonNode canonical(JsonNode value) {
        if(value.isObject()){var n=json.createObjectNode();var names=new TreeSet<String>();value.fieldNames().forEachRemaining(names::add);names.forEach(k->n.set(k,canonical(value.get(k))));return n;}
        if(value.isArray()){var n=json.createArrayNode();value.forEach(v->n.add(canonical(v)));return n;}return value;
    }
    private State replay(Connection c,UUID actor,UUID key,String hash)throws Exception {
        try(var q=c.prepareStatement("SELECT request_sha256,result_json::text FROM app.player_profile_submission WHERE user_id=? AND idempotency_key=?")) {
            q.setObject(1,actor);q.setObject(2,key);try(var r=q.executeQuery()){if(r.next()){if(!hash.equals(r.getString(1)))throw new ProfileFailure("idempotency_conflict");return snapshot(json.readTree(r.getString(2)));}}
        }return null;
    }
    private void receipt(Connection c,UUID actor,UUID key,String hash,State state)throws Exception {
        try(var q=c.prepareStatement("INSERT INTO app.player_profile_submission(user_id,idempotency_key,request_sha256,result_json) VALUES(?,?,?,?::jsonb)")) {
            q.setObject(1,actor);q.setObject(2,key);q.setString(3,hash);q.setString(4,json.writeValueAsString(snapshot(state)));q.executeUpdate();
        }
    }
    private void check(State state,long expected) {
        if(!state.onboardingCompleted())throw new ProfileFailure("onboarding_required");
        if(state.revision()!=expected)throw new ProfileFailure("revision_conflict");
        if(expected==9007199254740991L)throw new ProfileFailure("invalid_input");
    }
    private void save(Connection c,UUID actor,long revision,ProfileDraft draft,String resume)throws Exception {
        for(UUID id:draft.photoIds())photo(c,actor,id);
        try(var q=c.prepareStatement("INSERT INTO app.player_profile_draft(user_id,revision,draft,resume_section) VALUES(?,?,?::jsonb,?) ON CONFLICT(user_id) DO UPDATE SET revision=EXCLUDED.revision,draft=EXCLUDED.draft,resume_section=EXCLUDED.resume_section,updated_at=CURRENT_TIMESTAMP")) {
            q.setObject(1,actor);q.setLong(2,revision);q.setString(3,json.writeValueAsString(ProfileValues.wire(draft)));q.setString(4,resume);q.executeUpdate();
        }
    }
    private void prune(Connection c,UUID actor)throws SQLException {
        try(var q=c.prepareStatement("""
            DELETE FROM app.player_profile_photo p WHERE user_id=?
            AND NOT EXISTS(SELECT 1 FROM app.player_profile_draft d WHERE d.user_id=p.user_id AND jsonb_exists(d.draft->'photoIds',p.photo_id::text))
            AND NOT EXISTS(SELECT 1 FROM app.player_profile_publication b WHERE b.user_id=p.user_id AND jsonb_exists(b.snapshot->'photoIds',p.photo_id::text))
            """)) {q.setObject(1,actor);q.executeUpdate();}
    }
    public State submit(UUID actor,JsonNode command,boolean publishWeek) {
        return transaction(actor,c->{
            lock(c,actor);UUID key=UUID.fromString(command.path("idempotencyKey").asText());String hash=hash(json.writeValueAsBytes(
                publishWeek ? List.of("week-v2",canonical(command)) : canonical(command)));
            State replay=replay(c,actor,key,hash);if(replay!=null)return replay;
            State state=load(c,actor);check(state,command.path("expectedRevision").asLong());
            String op=command.path("operation").asText(),resume=state.nextSection();ObjectNode next=ProfileValues.wire(state.draft());
            List<String> fields=switch(op){case "saveBasics"->List.of("firstName","age","sportId");case "savePhotosBio"->List.of("photoIds","bio");case "saveGame"->List.of("skill","intensity","intents");case "saveLocation"->List.of("location");case "saveAvailability"->List.of("availability");case "saveRadius","saveResume","publish"->List.of();default->throw new ProfileFailure("invalid_input");};
            fields.forEach(k->next.set(k,command.get(k)));
            if (op.equals("saveRadius")) {
                if (!state.canSwipe() || state.draft().location()==null) throw new ProfileFailure("profile_required");
                int miles=command.path("radiusMiles").asInt();
                if (miles<1 || miles>62) throw new ProfileFailure("invalid_input");
                ((ObjectNode)next.get("location")).put("radiusMiles",miles);
                try(var q=c.prepareStatement("SELECT app.save_profile_radius(?)")) {
                    q.setInt(1,miles);
                    q.execute();
                }
            }
            ProfileDraft draft;
            try{draft=ProfileValues.read(next);}catch(RuntimeException invalid){throw new ProfileFailure("invalid_input");}
            if(op.equals("saveResume"))resume=command.path("section").asText();
            if(op.equals("publish")){if(!draft.complete())throw new ProfileFailure("profile_required",draft.missingRequirements());resume="overview";}
            save(c,actor,state.revision()+1,draft,resume);
            if(op.equals("publish")) {
                if (publishWeek) c.createStatement().execute("SET LOCAL scout.publish_week = 'week-v2'");
                c.createStatement().execute("SELECT app.publish_player_profile()");
            }
            prune(c,actor);State result=load(c,actor);receipt(c,actor,key,hash,result);return result;
        });
    }
    public State upload(UUID actor,UUID key,long expected,UUID replacement,byte[] jpeg) {
        if(jpeg==null||jpeg.length==0||jpeg.length>2097152)throw new ProfileFailure("invalid_input");
        return transaction(actor,c->{
            lock(c,actor);String hash=hash(("photo:"+expected+":"+replacement+":"+hash(jpeg)).getBytes(StandardCharsets.UTF_8));
            State replay=replay(c,actor,key,hash);if(replay!=null)return replay;
            State state=load(c,actor);check(state,expected);var ids=new ArrayList<>(state.draft().photoIds());
            int position=replacement==null?ids.size():ids.indexOf(replacement);
            if(position<0)throw new ProfileFailure("photo_not_found");
            if(replacement==null&&ids.size()>=3)throw new ProfileFailure("photo_limit");
            UUID id=UUID.randomUUID();try(var q=c.prepareStatement("INSERT INTO app.player_profile_photo(photo_id,user_id,jpeg) VALUES(?,?,?)")){q.setObject(1,id);q.setObject(2,actor);q.setBytes(3,jpeg);q.executeUpdate();}
            if(replacement==null)ids.add(id);else ids.set(position,id);
            var draft=state.draft();draft=new ProfileDraft(draft.firstName(),draft.age(),draft.sportId(),ids,draft.bio(),draft.skill(),draft.intensity(),draft.intents(),draft.location(),draft.availability());
            save(c,actor,state.revision()+1,draft,state.nextSection());prune(c,actor);State result=load(c,actor);receipt(c,actor,key,hash,result);return result;
        });
    }
    public byte[] photo(UUID actor,UUID id){return transaction(actor,c->photo(c,actor,id));}
    private byte[] photo(Connection c,UUID actor,UUID id)throws SQLException {
        try(var q=c.prepareStatement("SELECT jpeg FROM app.player_profile_photo WHERE user_id=? AND photo_id=? UNION ALL SELECT jpeg FROM app.onboarding_photo WHERE user_id=? AND photo_id=? LIMIT 1")) {
            q.setObject(1,actor);q.setObject(2,id);q.setObject(3,actor);q.setObject(4,id);try(var r=q.executeQuery()){if(r.next())return r.getBytes(1);}
        }throw new ProfileFailure("photo_not_found");
    }
}
