package com.scout.backend.infrastructure.onboarding;

import com.scout.backend.domain.onboarding.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import javax.sql.DataSource;
import java.sql.*;
import java.util.UUID;
import java.security.MessageDigest;
import java.util.HexFormat;

/** Actor context and all row predicates derive exclusively from the verified account. */
public final class JdbcOnboardingRepository implements OnboardingRepository {
    private final DataSource source;
    private final ObjectMapper json=new ObjectMapper();
    public JdbcOnboardingRepository(DataSource source) { this.source=source; }
    public OnboardingState read(UUID actor) { return transaction(actor, connection -> load(connection,actor)); }
    public OnboardingState submit(UUID actor, OnboardingCommand command) {
        return transaction(actor, connection -> {
            // Serializes even two first submissions where no draft row exists yet.
            try(var lock=connection.prepareStatement("SELECT pg_advisory_xact_lock(hashtextextended(?, 0))")) {
                lock.setString(1,actor.toString());lock.execute();
            }
            String hash=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(json.writeValueAsBytes(command)));
            try(var query=connection.prepareStatement("SELECT request_sha256, result_json::text FROM app.onboarding_submission WHERE user_id=? AND idempotency_key=?")) {
                query.setObject(1,actor);query.setObject(2,command.idempotencyKey());
                try(var rows=query.executeQuery()) { if(rows.next()) {
                    if(!hash.equals(rows.getString(1))) throw new OnboardingFailure("idempotency_conflict");
                    return json.readValue(rows.getString(2),OnboardingState.class);
                }}
            }
            var next=OnboardingTransitions.apply(load(connection,actor),command);
            try(var write=connection.prepareStatement("INSERT INTO app.onboarding_draft(user_id,revision,current_step,reached_step,first_name,age,sport_id,completed_at) VALUES(?,?,?,?,?,?,?,CASE WHEN ? THEN CURRENT_TIMESTAMP ELSE NULL END) ON CONFLICT(user_id) DO UPDATE SET revision=EXCLUDED.revision,current_step=EXCLUDED.current_step,reached_step=EXCLUDED.reached_step,first_name=EXCLUDED.first_name,age=EXCLUDED.age,sport_id=EXCLUDED.sport_id,completed_at=EXCLUDED.completed_at,updated_at=CURRENT_TIMESTAMP")) {
                write.setObject(1,actor);write.setLong(2,next.revision());write.setInt(3,next.currentStep());write.setInt(4,next.reachedStep());write.setString(5,next.firstName());write.setObject(6,next.age());write.setString(7,next.sportId());write.setBoolean(8,next.completed());write.executeUpdate();
            }
            if(next.photoId()!=null) photo(connection,actor,next.photoId());
            try(var write=connection.prepareStatement("UPDATE app.onboarding_draft SET location_status=?,latitude=?,longitude=?,photo_status=?,photo_id=? WHERE user_id=?")) {
                write.setString(1,next.locationStatus());write.setObject(2,next.latitude());write.setObject(3,next.longitude());write.setString(4,next.photoStatus());write.setObject(5,next.photoId());write.setObject(6,actor);write.executeUpdate();
            }
            if(next.completed()) try(var write=connection.prepareStatement("INSERT INTO app.starter_profile(user_id,first_name,age,sport_id,latitude,longitude,photo_id) VALUES(?,?,?,?,?,?,?)")) {
                write.setObject(1,actor);write.setString(2,next.firstName());write.setInt(3,next.age());write.setString(4,next.sportId());write.setObject(5,next.latitude());write.setObject(6,next.longitude());write.setObject(7,next.photoId());write.executeUpdate();
            }
            try(var write=connection.prepareStatement("INSERT INTO app.onboarding_submission(user_id,idempotency_key,request_sha256,result_json) VALUES(?,?,?,?::jsonb)")) {
                write.setObject(1,actor);write.setObject(2,command.idempotencyKey());write.setString(3,hash);write.setString(4,json.writeValueAsString(next));write.executeUpdate();
            }
            return next;
        });
    }
    public Photo upload(UUID actor,UUID key,long expectedRevision,byte[] jpeg) {
        return transaction(actor, connection -> {
            try(var lock=connection.prepareStatement("SELECT pg_advisory_xact_lock(hashtextextended(?, 0))")) { lock.setString(1,actor.toString());lock.execute(); }
            String hash=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(jpeg));
            hash=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(("photo:"+expectedRevision+":"+hash).getBytes(java.nio.charset.StandardCharsets.UTF_8)));
            try(var query=connection.prepareStatement("SELECT request_sha256,result_json::text FROM app.onboarding_submission WHERE user_id=? AND idempotency_key=?")) {
                query.setObject(1,actor);query.setObject(2,key);
                try(var rows=query.executeQuery()) { if(rows.next()) {
                    if(!hash.equals(rows.getString(1))) throw new OnboardingFailure("idempotency_conflict");
                    var saved=json.readTree(rows.getString(2));
                    try { var existing=photo(connection,actor,key);return new Photo(key,saved.path("revision").asLong(),existing.jpeg()); }
                    catch(OnboardingFailure missing) { throw new OnboardingFailure("photo_superseded"); }
                }}
            }
            var state=load(connection,actor);
            if(state.revision()!=expectedRevision) throw new OnboardingFailure("revision_conflict");
            if(state.completed() || state.currentStep()!=4) throw new OnboardingFailure("invalid_transition");
            // Clear the prior draft reference before replacing the one bounded private image.
            try(var clear=connection.prepareStatement("UPDATE app.onboarding_draft SET photo_id=NULL,photo_status='unset' WHERE user_id=?")) {clear.setObject(1,actor);clear.executeUpdate();}
            try(var write=connection.prepareStatement("INSERT INTO app.onboarding_photo(user_id,photo_id,jpeg) VALUES(?,?,?) ON CONFLICT(user_id) DO UPDATE SET photo_id=EXCLUDED.photo_id,jpeg=EXCLUDED.jpeg")) {
                write.setObject(1,actor);write.setObject(2,key);write.setBytes(3,jpeg);write.executeUpdate();
            }
            long revision=state.revision()+1;
            try(var write=connection.prepareStatement("UPDATE app.onboarding_draft SET photo_id=?,photo_status='saved',revision=?,updated_at=CURRENT_TIMESTAMP WHERE user_id=?")) {write.setObject(1,key);write.setLong(2,revision);write.setObject(3,actor);write.executeUpdate();}
            try(var write=connection.prepareStatement("INSERT INTO app.onboarding_submission(user_id,idempotency_key,request_sha256,result_json) VALUES(?,?,?,?::jsonb)")) {
                write.setObject(1,actor);write.setObject(2,key);write.setString(3,hash);write.setString(4,json.writeValueAsString(java.util.Map.of("photoId",key.toString(),"revision",revision)));write.executeUpdate();
            }
            return new Photo(key,revision,jpeg);
        });
    }
    public Photo photo(UUID actor,UUID id) { return transaction(actor,c -> photo(c,actor,id)); }
    private Photo photo(Connection c,UUID actor,UUID id) throws SQLException {
        try(var query=c.prepareStatement("SELECT jpeg FROM app.onboarding_photo WHERE user_id=? AND photo_id=?")) {
            query.setObject(1,actor);query.setObject(2,id);
            try(var rows=query.executeQuery()) { if(rows.next()) return new Photo(id,0,rows.getBytes(1)); }
        }
        throw new OnboardingFailure("photo_not_found");
    }
    private OnboardingState load(Connection connection, UUID actor) throws SQLException {
        try(var query=connection.prepareStatement("SELECT revision,current_step,reached_step,first_name,age,sport_id,completed_at IS NOT NULL,location_status,latitude,longitude,photo_status,photo_id FROM app.onboarding_draft WHERE user_id=?")) {
            query.setObject(1,actor);
            try(var rows=query.executeQuery()) {
                if(!rows.next()) return OnboardingState.fresh(actor);
                return new OnboardingState(actor,rows.getLong(1),rows.getInt(2),rows.getInt(3),rows.getString(4),(Integer)rows.getObject(5),rows.getString(6),rows.getBoolean(7),rows.getString(8),(Double)rows.getObject(9),(Double)rows.getObject(10),rows.getString(11),(UUID)rows.getObject(12));
            }
        }
    }
    @FunctionalInterface private interface Work<T> { T run(Connection connection) throws Exception; }
    private <T> T transaction(UUID actor, Work<T> work) {
        try(var connection=source.getConnection()) {
            connection.setAutoCommit(false);
            try {
                try(var role=connection.createStatement()) { role.execute("SET LOCAL ROLE scout_app_runtime"); }
                try(var context=connection.prepareStatement("SELECT set_config('scout.actor', ?, true)")) { context.setString(1,actor.toString());context.execute(); }
                T result=work.run(connection);connection.commit();return result;
            } catch(Exception failure) {
                try { connection.rollback(); } catch(SQLException rollback) { failure.addSuppressed(rollback); }
                if(failure instanceof OnboardingFailure domain) throw domain;
                throw new OnboardingFailure("storage_unavailable");
            }
        } catch(SQLException failure) { throw new OnboardingFailure("storage_unavailable"); }
    }
}
