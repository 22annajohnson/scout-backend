package com.scout.backend.infrastructure.swipe;

import com.scout.backend.domain.swipe.*;
import com.scout.backend.domain.swipe.SwipeRepository.*;
import javax.sql.DataSource;
import java.sql.*;
import java.util.*;

/** All JDBC work runs under the restricted role with a transaction-local verified actor. */
public final class JdbcSwipeRepository implements SwipeRepository {
    private final DataSource source;
    private final SwipePhotoObjects objects;
    private final com.scout.backend.infrastructure.profile.ProfileDiscovery profiles;
    public JdbcSwipeRepository(DataSource source) { this(source, SwipePhotoObjects.unavailable()); }
    public JdbcSwipeRepository(DataSource source, SwipePhotoObjects objects) { this(source,objects,null); }
    public JdbcSwipeRepository(DataSource source, SwipePhotoObjects objects,com.scout.backend.infrastructure.profile.ProfileDiscovery profiles) { this.source=source;this.objects=objects;this.profiles=profiles; }
    @FunctionalInterface private interface Work<T> { T run(Connection c) throws SQLException; }
    private <T> T transaction(UUID actor, Work<T> work) {
        try (var c = source.getConnection()) {
            c.setTransactionIsolation(Connection.TRANSACTION_SERIALIZABLE);
            c.setAutoCommit(false);
            try {
                c.createStatement().execute("SET LOCAL ROLE scout_app_runtime");
                try (var q = c.prepareStatement("SELECT set_config('scout.actor', ?, true)")) {
                    q.setString(1, actor.toString()); q.execute();
                }
                try (var q = c.prepareStatement("SELECT 1 FROM app.starter_profile WHERE user_id = ?")) {
                    q.setObject(1, actor);
                    try (var rows = q.executeQuery()) {
                        if (!rows.next()) throw new SwipeFailure("onboarding_required");
                    }
                }
                T result = work.run(c); c.commit(); return result;
            } catch (SQLException | RuntimeException failure) {
                c.rollback(); throw failure;
            }
        } catch (SQLException failure) { throw new SwipeFailure("storage_unavailable"); }
    }
    @Override public List<Candidate> candidates(UUID actor) {
        return transaction(actor, c -> {
            if(profiles!=null)return profiles.candidates(c,actor);
            var result = new ArrayList<Candidate>();
            try (var q = c.prepareStatement("""
                SELECT p.candidate_id, p.name, p.age, p.introduction, p.development_profile,
                    EXISTS (SELECT 1 FROM app.swipe_like l WHERE l.sender_user_id=p.user_id
                        AND l.recipient_user_id=NULLIF(current_setting('scout.actor', true),'')::uuid) AS incoming_like
                FROM app.swipe_profile p
                WHERE EXISTS (SELECT 1 FROM app.swipe_photo f WHERE f.candidate_id=p.candidate_id)
                  AND NOT EXISTS (SELECT 1 FROM app.swipe_action a WHERE a.user_id=? AND a.candidate_id=p.candidate_id)
                ORDER BY p.candidate_id LIMIT 10
                """)) {
                q.setObject(1, actor);
                try (var rows = q.executeQuery()) {
                    while (rows.next()) {
                        UUID id = rows.getObject(1, UUID.class);
                        result.add(new Candidate(id, rows.getString(2), rows.getInt(3), rows.getString(4),
                            "Pickleball", rows.getBoolean(5), photos(c, id), rows.getBoolean(6)));
                    }
                }
            }
            return List.copyOf(result);
        });
    }
    private List<Photo> photos(Connection c, UUID candidate) throws SQLException {
        var photos = new ArrayList<Photo>();
        try (var q = c.prepareStatement("SELECT photo_id, accessibility_label FROM app.swipe_photo WHERE candidate_id=? ORDER BY position")) {
            q.setObject(1, candidate);
            try (var rows = q.executeQuery()) {
                while (rows.next()) photos.add(new Photo(rows.getObject(1, UUID.class), rows.getString(2)));
            }
        }
        return photos;
    }
    @Override public Page page(UUID actor, int miles) {
        if (profiles == null) return SwipeRepository.super.page(actor, miles);
        return transaction(actor, c -> profiles.page(c, actor, miles));
    }
    @Override public Receipt submit(UUID actor, Command command) {
        return submit(actor, command, 0);
    }
    @Override public Receipt submit(UUID actor, Command command, int miles) {
        if (profiles == null && miles != 0) throw new SwipeFailure("invalid_input");
        if (command == null || command.idempotencyKey() == null || command.candidateId() == null || command.decision() == null)
            throw new SwipeFailure("invalid_input");
        return transaction(actor, c -> {
            // Serialize this actor's retries and decisions without blocking other users.
            try (var q = c.prepareStatement("SELECT pg_advisory_xact_lock(hashtextextended(?, 0))")) {
                q.setString(1, actor.toString()); q.execute();
            }
            try (var q = c.prepareStatement("SELECT candidate_id, decision, match_status, match_id FROM app.swipe_submission WHERE user_id=? AND idempotency_key=?")) {
                q.setObject(1, actor); q.setObject(2, command.idempotencyKey());
                try (var rows = q.executeQuery()) {
                    if (rows.next()) {
                        if (!command.candidateId().equals(rows.getObject(1, UUID.class)) || !command.decision().name().equals(rows.getString(2)))
                            throw new SwipeFailure("idempotency_conflict");
                        return new Receipt(actor, command.idempotencyKey(), command.candidateId(), command.decision(),
                            "saved", rows.getString(3), rows.getObject(4, UUID.class));
                    }
                }
            }
            boolean saved = false;
            try (var q = c.prepareStatement("SELECT decision FROM app.swipe_action WHERE user_id=? AND candidate_id=?")) {
                q.setObject(1, actor); q.setObject(2, command.candidateId());
                try (var rows = q.executeQuery()) {
                    if (rows.next()) {
                        if (!command.decision().name().equals(rows.getString(1))) throw new SwipeFailure("already_actioned");
                        saved = true;
                    }
                }
            }
            if (!saved) {
                if(profiles!=null)profiles.authorize(c,actor,command.candidateId(),miles);
                // RLS excludes actor/unpublished/inactive profiles in this serializable transaction.
                try (var q = c.prepareStatement("""
                    SELECT p.candidate_id FROM app.swipe_profile p
                    WHERE p.candidate_id=? AND EXISTS
                        (SELECT 1 FROM app.swipe_photo f WHERE f.candidate_id=p.candidate_id)
                    """)) {
                    q.setObject(1, command.candidateId());
                    try (var rows = q.executeQuery()) {
                        if (!rows.next()) throw new SwipeFailure("candidate_unavailable");
                    }
                }
                try (var q = c.prepareStatement("INSERT INTO app.swipe_action(user_id,candidate_id,decision) VALUES (?,?,?)")) {
                    q.setObject(1, actor); q.setObject(2, command.candidateId()); q.setString(3, command.decision().name()); q.executeUpdate();
                }
            }
            UUID matchId = !saved && command.decision() == Decision.like ? match(c, actor, command.candidateId()) : null;
            String matchStatus = matchId == null ? "none" : "matched";
            try (var q = c.prepareStatement("INSERT INTO app.swipe_submission(user_id,idempotency_key,candidate_id,decision,match_status,match_id) VALUES (?,?,?,?,?,?)")) {
                q.setObject(1, actor); q.setObject(2, command.idempotencyKey()); q.setObject(3, command.candidateId());
                q.setString(4, command.decision().name()); q.setString(5, matchStatus); q.setObject(6, matchId); q.executeUpdate();
            }
            return new Receipt(actor, command.idempotencyKey(), command.candidateId(), command.decision(), "saved", matchStatus, matchId);
        });
    }
    private UUID match(Connection c, UUID actor, UUID candidate) throws SQLException {
        // Projection exposes only participant likes, never other users' passes.
        try (var q = c.prepareStatement("""
            INSERT INTO app.swipe_like(sender_user_id,recipient_user_id,candidate_id)
            SELECT ?,p.user_id,p.candidate_id FROM app.swipe_profile p WHERE p.candidate_id=?
            ON CONFLICT (sender_user_id,recipient_user_id) DO NOTHING
            """)) {
            q.setObject(1,actor); q.setObject(2,candidate); q.executeUpdate();
        }
        UUID peer;
        try (var q = c.prepareStatement("SELECT recipient_user_id FROM app.swipe_like WHERE sender_user_id=? AND candidate_id=?")) {
            q.setObject(1,actor); q.setObject(2,candidate);
            try(var rows=q.executeQuery()) { if(!rows.next()) return null; peer=rows.getObject(1,UUID.class); }
        }
        // PostgreSQL compares UUIDs as unsigned bytes; canonical strings preserve that order.
        UUID low=actor.toString().compareTo(peer.toString())<0?actor:peer;
        UUID high=low.equals(actor)?peer:actor;
        try (var q = c.prepareStatement("""
            INSERT INTO app.swipe_match(match_id,user_low,user_high)
            SELECT ?,?,? WHERE EXISTS (SELECT 1 FROM app.swipe_like WHERE sender_user_id=? AND recipient_user_id=?)
            ON CONFLICT (user_low,user_high) DO NOTHING
            RETURNING match_id
            """)) {
            q.setObject(1,UUID.randomUUID()); q.setObject(2,low); q.setObject(3,high);
            q.setObject(4,peer); q.setObject(5,actor);
            // Only the action that creates the match gets a celebration receipt.
            // A retry with the original key still returns its immutable saved receipt above.
            try(var rows=q.executeQuery()) { return rows.next()?rows.getObject(1,UUID.class):null; }
        }
    }
    @Override public byte[] photo(UUID actor, UUID candidate, UUID photo) {
        // Release the database connection before network I/O. Only authorized metadata leaves this transaction.
        record Source(byte[] jpeg, String key, String hash, int size) {}
        Source source = transaction(actor, c -> {
            try (var q = c.prepareStatement("""
                SELECT f.jpeg, f.object_key, f.object_sha256, f.object_bytes, p.development_profile
                FROM app.swipe_photo f JOIN app.swipe_profile p USING(candidate_id)
                WHERE f.candidate_id=? AND f.photo_id=?
                """)) {
                q.setObject(1, candidate); q.setObject(2, photo);
                try (var rows = q.executeQuery()) {
                    if (!rows.next()) throw new SwipeFailure("photo_not_found");
                    if (rows.getString(2) != null && !rows.getBoolean(5)) throw new SwipeFailure("storage_unavailable");
                    return new Source(rows.getBytes(1), rows.getString(2), rows.getString(3), rows.getInt(4));
                }
            }
        });
        return source.jpeg() != null ? source.jpeg() : objects.read(source.key(), source.hash(), source.size());
    }
}
