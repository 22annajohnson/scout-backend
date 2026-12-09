package com.scout.backend.infrastructure.swipe;

import com.scout.backend.domain.swipe.*;
import com.scout.backend.domain.swipe.SwipeRepository.*;
import javax.sql.DataSource;
import java.sql.*;
import java.util.*;

/** All JDBC work runs under the restricted role with a transaction-local verified actor. */
public final class JdbcSwipeRepository implements SwipeRepository {
    private final DataSource source;
    public JdbcSwipeRepository(DataSource source) { this.source = source; }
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
            var result = new ArrayList<Candidate>();
            try (var q = c.prepareStatement("""
                SELECT p.candidate_id, p.name, p.age, p.introduction, p.development_profile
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
                            "Pickleball", rows.getBoolean(5), photos(c, id)));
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
    @Override public Receipt submit(UUID actor, Command command) {
        if (command == null || command.idempotencyKey() == null || command.candidateId() == null || command.decision() == null)
            throw new SwipeFailure("invalid_input");
        return transaction(actor, c -> {
            // Serialize this actor's retries and decisions without blocking other users.
            try (var q = c.prepareStatement("SELECT pg_advisory_xact_lock(hashtextextended(?, 0))")) {
                q.setString(1, actor.toString()); q.execute();
            }
            try (var q = c.prepareStatement("SELECT candidate_id, decision FROM app.swipe_submission WHERE user_id=? AND idempotency_key=?")) {
                q.setObject(1, actor); q.setObject(2, command.idempotencyKey());
                try (var rows = q.executeQuery()) {
                    if (rows.next()) {
                        if (!command.candidateId().equals(rows.getObject(1, UUID.class)) || !command.decision().name().equals(rows.getString(2)))
                            throw new SwipeFailure("idempotency_conflict");
                        return Receipt.saved(actor, command);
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
            try (var q = c.prepareStatement("INSERT INTO app.swipe_submission(user_id,idempotency_key,candidate_id,decision) VALUES (?,?,?,?)")) {
                q.setObject(1, actor); q.setObject(2, command.idempotencyKey()); q.setObject(3, command.candidateId());
                q.setString(4, command.decision().name()); q.executeUpdate();
            }
            return Receipt.saved(actor, command);
        });
    }
    @Override public byte[] photo(UUID actor, UUID candidate, UUID photo) {
        return transaction(actor, c -> {
            try (var q = c.prepareStatement("SELECT jpeg FROM app.swipe_photo WHERE candidate_id=? AND photo_id=?")) {
                q.setObject(1, candidate); q.setObject(2, photo);
                try (var rows = q.executeQuery()) {
                    if (!rows.next()) throw new SwipeFailure("photo_not_found");
                    return rows.getBytes(1);
                }
            }
        });
    }
}
