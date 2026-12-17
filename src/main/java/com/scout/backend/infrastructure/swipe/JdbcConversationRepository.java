package com.scout.backend.infrastructure.swipe;

import com.scout.backend.domain.swipe.SwipeFailure;
import java.sql.*;
import java.time.Instant;
import java.util.*;
import javax.sql.DataSource;

/** One text thread per match. Actor comes from verified session context only. */
public final class JdbcConversationRepository {
    private final DataSource source;
    public JdbcConversationRepository(DataSource source) { this.source = source; }

    public record Message(UUID clientMessageId, long sequence, boolean fromMe, String text, Instant sentAt) {}
    public record History(List<Message> messages, Long nextBefore, long readThrough, String peerName) {}
    private static final String COLUMNS = """
        client_message_id, position, sender_id=current_setting('scout.actor')::uuid, body, sent_at
        """;

    private static Message message(ResultSet row) throws SQLException {
        return new Message(row.getObject(1,UUID.class),row.getLong(2),row.getBoolean(3),
            row.getString(4),row.getTimestamp(5).toInstant());
    }

    @FunctionalInterface private interface Work<T> { T run(Connection c) throws SQLException; }

    private <T> T transaction(UUID actor, UUID match, boolean writing, Work<T> work) {
        try (var c = source.getConnection()) {
            c.setTransactionIsolation(writing ? Connection.TRANSACTION_READ_COMMITTED : Connection.TRANSACTION_REPEATABLE_READ);
            c.setAutoCommit(false);
            try {
                try (var s = c.createStatement()) { s.execute("SET LOCAL ROLE scout_app_runtime"); }
                try (var q = c.prepareStatement("SELECT set_config('scout.actor',?,true)")) {
                    q.setString(1,actor.toString());
                    q.execute();
                }
                // Serialize sends per thread. The following statement sees the previous commit.
                if (writing) try (var q = c.prepareStatement("SELECT pg_advisory_xact_lock(?)")) {
                    q.setLong(1,match.getMostSignificantBits() ^ match.getLeastSignificantBits());
                    q.execute();
                }
                try (var q = c.prepareStatement("SELECT app.can_message(?)")) {
                    q.setObject(1,match);
                    try (var rows = q.executeQuery()) {
                        if (!rows.next() || !rows.getBoolean(1)) throw new SwipeFailure("match_not_found");
                    }
                }
                T result = work.run(c);
                c.commit();
                return result;
            } catch (SQLException | RuntimeException failure) {
                c.rollback();
                throw failure;
            }
        } catch (SQLException failure) {
            throw new SwipeFailure("storage_unavailable");
        }
    }

    public Message send(UUID actor, UUID match, UUID key, String text) {
        if (key == null || text == null || text.isBlank() || text.indexOf(0) >= 0
                || text.codePointCount(0,text.length()) > 2000) throw new SwipeFailure("invalid_input");
        return transaction(actor,match,true,c -> {
            try (var q = c.prepareStatement("SELECT " + COLUMNS + """
                    FROM app.match_message WHERE match_id=? AND sender_id=current_setting('scout.actor')::uuid
                    AND client_message_id=?
                    """)) {
                q.setObject(1,match);
                q.setObject(2,key);
                try (var rows = q.executeQuery()) {
                    if (rows.next()) {
                        var stored = message(rows);
                        if (!stored.text().equals(text)) throw new SwipeFailure("idempotency_conflict");
                        return stored;
                    }
                }
            }
            try (var q = c.prepareStatement("""
                    INSERT INTO app.match_message(match_id,position,client_message_id,body)
                    SELECT ?,coalesce(max(position),0)+1,?,? FROM app.match_message WHERE match_id=?
                    RETURNING
                    """ + COLUMNS)) {
                q.setObject(1,match);
                q.setObject(2,key);
                q.setString(3,text);
                q.setObject(4,match);
                try (var rows = q.executeQuery()) {
                    rows.next();
                    return message(rows);
                }
            }
        });
    }

    public History history(UUID actor, UUID match, Long before) {
        if (before != null && before < 1) throw new SwipeFailure("invalid_input");
        return transaction(actor,match,false,c -> {
            var items = new ArrayList<Message>();
            try (var q = c.prepareStatement("SELECT " + COLUMNS + """
                    FROM app.match_message WHERE match_id=? AND position<? ORDER BY position DESC LIMIT 31
                    """)) {
                q.setObject(1,match);
                q.setLong(2,before == null ? Long.MAX_VALUE : before);
                try (var rows = q.executeQuery()) { while (rows.next()) items.add(message(rows)); }
            }
            boolean more = items.size() > 30;
            if (more) items.removeLast();
            Collections.reverse(items);
            try (var q = c.prepareStatement("""
                    SELECT coalesce(r.position,0),p.name
                    FROM app.match_event e JOIN app.swipe_profile p ON p.candidate_id=e.peer_candidate_id
                    LEFT JOIN app.message_read_position r ON r.match_id=e.match_id
                    WHERE e.match_id=?
                    """)) {
                q.setObject(1,match);
                try (var rows = q.executeQuery()) {
                    if (!rows.next()) throw new SwipeFailure("match_not_found");
                    return new History(List.copyOf(items),more ? items.getFirst().sequence() : null,
                        rows.getLong(1), rows.getString(2));
                }
            }
        });
    }

    public long read(UUID actor, UUID match, long through) {
        return transaction(actor,match,true,c -> {
            try (var q = c.prepareStatement("""
                    INSERT INTO app.message_read_position AS r(match_id,position)
                    SELECT match_id,position FROM app.match_message WHERE match_id=? AND position=?
                    ON CONFLICT(match_id,reader_id) DO UPDATE SET position=greatest(r.position,excluded.position)
                    RETURNING position
                    """)) {
                q.setObject(1,match);
                q.setLong(2,through);
                try (var rows = q.executeQuery()) {
                    if (!rows.next()) throw new SwipeFailure("invalid_input");
                    return rows.getLong(1);
                }
            }
        });
    }
}
