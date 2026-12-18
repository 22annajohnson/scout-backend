package com.scout.backend.infrastructure.swipe;

import com.scout.backend.domain.swipe.*;
import javax.sql.DataSource;
import java.sql.*;
import java.util.*;

/** Actor-scoped event state; GETs never acknowledge or create matches. */
public final class JdbcMatchInboxRepository implements MatchInboxRepository {
    private final DataSource source;
    private final SwipeRepository photos;
    public JdbcMatchInboxRepository(DataSource source,SwipeRepository photos){this.source=source;this.photos=photos;}
    @FunctionalInterface private interface Work<T>{T run(Connection c)throws SQLException;}
    private <T>T transaction(UUID actor,Work<T> work){
        try(var c=source.getConnection()){
            c.setAutoCommit(false);c.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);
            try{
                c.createStatement().execute("SET LOCAL ROLE scout_app_runtime");
                try(var q=c.prepareStatement("SELECT set_config('scout.actor',?,true)")){q.setString(1,actor.toString());q.execute();}
                T result=work.run(c);c.commit();return result;
            }catch(SQLException|RuntimeException failure){c.rollback();throw failure;}
        }catch(SQLException failure){throw new SwipeFailure("storage_unavailable");}
    }
    private static final String SELECT="""
        SELECT e.event_id,e.match_id,e.peer_candidate_id,e.created_at,e.inbox_seen_at IS NULL,
            e.delivery='earlier' AND e.banner_seen_at IS NULL,
            e.delivery='completing' AND e.celebration_seen_at IS NULL,
            (SELECT f.photo_id FROM app.swipe_photo f WHERE f.candidate_id=p.candidate_id ORDER BY f.position LIMIT 1),
            p.name,p.candidate_id IS NOT NULL
        FROM app.match_event e LEFT JOIN app.swipe_profile p ON p.candidate_id=e.peer_candidate_id
        """;
    private Event row(ResultSet r)throws SQLException{
        return new Event(r.getObject(1,UUID.class),r.getObject(2,UUID.class),r.getObject(3,UUID.class),
            r.getTimestamp(4).toInstant().toString(),r.getBoolean(5),r.getBoolean(6),r.getBoolean(7),
            r.getObject(8,UUID.class),r.getString(9),r.getBoolean(10));
    }
    @Override public Page page(UUID actor,UUID cursor,UUID focus,boolean onlyNew){
        return load(actor,cursor,focus,onlyNew,false);
    }
    @Override public Page messages(UUID actor,UUID cursor,UUID focus){
        return load(actor,cursor,focus,false,true);
    }
    private Page load(UUID actor,UUID cursor,UUID focus,boolean onlyNew,boolean messages){return transaction(actor,c->{
        if(cursor!=null&&focus!=null)throw new SwipeFailure("invalid_input");
        UUID anchor=focus!=null?focus:cursor;
        if(anchor!=null)try(var q=c.prepareStatement("SELECT 1 FROM app.match_event WHERE event_id=?")){
            q.setObject(1,anchor);try(var r=q.executeQuery()){if(!r.next())throw new SwipeFailure(focus!=null?"match_not_found":"invalid_input");}
        }
        var events=new ArrayList<Event>();
        String comparison=focus!=null?"<=":"<";
        // Use the same ordering key for the page and its anchor. Reading a thread
        // must not move it, and scheduled start times are not conversation activity.
        String activity = messages ? """
            greatest(e.created_at,
                (SELECT m.sent_at FROM app.match_message m WHERE m.match_id=e.match_id
                    ORDER BY m.position DESC LIMIT 1),
                (SELECT max(greatest(g.created_at,g.responded_at)) FROM app.singles_game g
                    WHERE g.match_id=e.match_id))
            """ : "e.created_at";
        String query = """
            WITH activity AS (
                SELECT e.event_id, %s AS last_at FROM app.match_event e
            )
            %s
            JOIN activity a ON a.event_id=e.event_id
            WHERE (?=false OR e.inbox_seen_at IS NULL)
                AND (?::uuid IS NULL OR (a.last_at,e.event_id) %s
                    (SELECT last_at,event_id FROM activity WHERE event_id=?))
            ORDER BY a.last_at DESC,e.event_id DESC LIMIT 21
            """.formatted(activity,SELECT,comparison);
        try(var q=c.prepareStatement(query)){
            q.setBoolean(1,onlyNew);q.setObject(2,anchor);q.setObject(3,anchor);
            try(var r=q.executeQuery()){while(r.next())events.add(row(r));}
        }
        UUID next=events.size()>20?events.get(19).eventId():null;
        if(events.size()>20)events.remove(20);
        var notifications=new ArrayList<Event>();
        try(var q=c.prepareStatement(SELECT+" WHERE e.delivery='earlier' AND e.banner_seen_at IS NULL ORDER BY e.created_at,e.event_id LIMIT 5")){
            try(var r=q.executeQuery()){while(r.next())notifications.add(row(r));}
        }
        var invites=new ArrayList<Invite>();
        var previews=new HashMap<UUID,Preview>();
        if(messages){
            var ids=java.util.stream.Stream.concat(events.stream(),notifications.stream())
                .filter(Event::available).map(Event::matchId).distinct().toArray(UUID[]::new);
            if(ids.length>0)try(var q=c.prepareStatement("""
                SELECT game_id, match_id, starts_at FROM app.singles_game
                WHERE match_id=ANY(?) AND proposer<>? AND status='pending' AND starts_at>now()
                ORDER BY created_at DESC,game_id LIMIT 30
                """)){
                q.setArray(1,c.createArrayOf("uuid",ids)); q.setObject(2,actor);
                try(var r=q.executeQuery()){
                    while(r.next())invites.add(new Invite(r.getObject(1,UUID.class),r.getObject(2,UUID.class),
                        r.getTimestamp(3).toInstant().toString()));
                }
            }
            if(ids.length>0)try(var q=c.prepareStatement("""
                SELECT t.id,m.client_message_id,m.position,m.sender_id=t.actor,m.body,m.sent_at,
                    EXISTS(SELECT FROM app.match_message incoming
                        WHERE incoming.match_id=t.id AND incoming.sender_id<>t.actor
                        AND incoming.position>coalesce(r.position,0))
                FROM (SELECT unnest(?::uuid[]) id, ?::uuid actor) t
                CROSS JOIN LATERAL (SELECT * FROM app.match_message
                    WHERE match_id=t.id ORDER BY position DESC LIMIT 1) m
                LEFT JOIN app.message_read_position r ON r.match_id=t.id AND r.reader_id=t.actor
                """)){
                q.setArray(1,c.createArrayOf("uuid",ids));q.setObject(2,actor);
                try(var r=q.executeQuery()){
                    while(r.next())previews.put(r.getObject(1,UUID.class),new Preview(r.getObject(2,UUID.class),
                        r.getLong(3),r.getBoolean(4),r.getString(5),r.getTimestamp(6).toInstant().toString(),r.getBoolean(7)));
                }
            }
        }
        return new Page(List.copyOf(events),List.copyOf(notifications),next,Map.copyOf(previews),List.copyOf(invites));
    });}
    @Override public Event detail(UUID actor,UUID match){return transaction(actor,c->{
        try(var q=c.prepareStatement(SELECT+" WHERE e.match_id=?")){
            q.setObject(1,match);try(var r=q.executeQuery()){if(!r.next())throw new SwipeFailure("match_not_found");return row(r);}
        }
    });}
    @Override public void acknowledge(UUID actor,UUID event,Ack kind){transaction(actor,c->{
        String column=switch(kind){case banner->"banner_seen_at";case inbox->"inbox_seen_at";case celebration->"celebration_seen_at";};
        try(var q=c.prepareStatement("UPDATE app.match_event SET "+column+"=COALESCE("+column+",CURRENT_TIMESTAMP) WHERE event_id=?")){
            q.setObject(1,event);if(q.executeUpdate()!=1)throw new SwipeFailure("match_not_found");
        }
        return null;
    });}
    @Override public byte[] photo(UUID actor,UUID match,UUID photo){
        Event event=detail(actor,match);
        if(!event.available())throw new SwipeFailure("photo_not_found");
        return photos.photo(actor,event.peerCandidateId(),photo);
    }
}
