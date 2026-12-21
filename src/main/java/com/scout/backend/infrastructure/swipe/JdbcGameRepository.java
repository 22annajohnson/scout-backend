package com.scout.backend.infrastructure.swipe;

import com.scout.backend.domain.swipe.SwipeFailure;
import java.sql.*;
import java.time.Instant;
import java.util.*;
import javax.sql.DataSource;

public final class JdbcGameRepository {
    private final JdbcConversationRepository threads;
    public JdbcGameRepository(DataSource source) { threads = new JdbcConversationRepository(source); }
    public record Game(UUID gameId, Instant startsAt, int durationMinutes, String court, boolean fromMe, String status,
                       Instant createdAt, Instant respondedAt, UUID replacesGameId) {
        public Game(UUID id,Instant start,int minutes,String court,boolean mine,String status,Instant created,Instant responded){this(id,start,minutes,court,mine,status,created,responded,null);}
        public Game(UUID id, Instant start, int minutes, String court, boolean mine, String status) {
            this(id,start,minutes,court,mine,status,null,null);
        }
    }
    public record Schedule(List<Game> games, Boolean free,List<String> busy) {
        public Schedule(List<Game> games, Boolean free) { this(games,free,null); }
    }

    private static final String SELECT = """
        SELECT game_id,starts_at,duration_minutes,court,proposer=current_setting('scout.actor')::uuid,status,created_at,responded_at,replaces_game_id
        FROM app.singles_game WHERE match_id=?
        """;

    private Game game(ResultSet r) throws SQLException {
        return new Game(r.getObject(1,UUID.class),r.getTimestamp(2).toInstant(),r.getInt(3),
            r.getString(4),r.getBoolean(5),r.getString(6),r.getTimestamp(7).toInstant(),
            r.getTimestamp(8)==null?null:r.getTimestamp(8).toInstant(),r.getObject(9,UUID.class));
    }

    private Game find(Connection c, UUID match, UUID id) throws SQLException {
        try(var q=c.prepareStatement(SELECT+" AND game_id=?")){
            q.setObject(1,match); q.setObject(2,id);
            try(var r=q.executeQuery()){return r.next()?game(r):null;}
        }
    }

    private boolean free(Connection c, UUID match, Instant start, int duration, UUID replacing) throws SQLException {
        if(start==null || start.getNano()!=0 || start.getEpochSecond()%60!=0 || duration<30 || duration>180)
            throw new SwipeFailure("invalid_input");
        try(var q=c.prepareStatement("SELECT app.game_free(?,?,?,?)")){
            q.setObject(1,match); q.setTimestamp(2,Timestamp.from(start)); q.setInt(3,duration); q.setObject(4,replacing);
            try(var r=q.executeQuery()){
                r.next();
                boolean value=r.getBoolean(1);
                if(r.wasNull()) throw new SwipeFailure("invalid_input");
                return value;
            }
        }
    }

    public Schedule schedule(UUID actor, UUID match, Instant start, Integer duration){
        return schedule(actor,match,start,duration,false);
    }

    public Schedule schedule(UUID actor, UUID match, Instant start, Integer duration, boolean grid){
        return schedule(actor,match,start,duration,grid,null);
    }

    public Schedule schedule(UUID actor, UUID match, Instant start, Integer duration, boolean grid,UUID replacing){
        if(replacing!=null && start==null)throw new SwipeFailure("invalid_input");
        if((start==null)!=(duration==null)) throw new SwipeFailure("invalid_input");
        return threads.transaction(actor,match,false,c->{
            var games=new ArrayList<Game>();
            try(var q=c.prepareStatement(SELECT+" ORDER BY greatest(created_at,responded_at) DESC,game_id LIMIT 30")){
                q.setObject(1,match);
                try(var r=q.executeQuery()){while(r.next())games.add(game(r));}
            }
            if(start==null)return new Schedule(List.copyOf(games),null);
            boolean available=free(c,match,start,duration,replacing);
            if(!grid)return new Schedule(List.copyOf(games),available);
            // Cover a full local day on either side of the selected quarter hour, including DST.
            var busy=new ArrayList<String>();
            try(var q=c.prepareStatement("""
                SELECT t FROM generate_series(?::timestamptz,?::timestamptz,interval '15 minutes') t
                WHERE app.game_free(?,t,?,?) IS NOT TRUE
                """)){
                q.setTimestamp(1,Timestamp.from(start.minusSeconds(90000)));
                q.setTimestamp(2,Timestamp.from(start.plusSeconds(90000)));
                q.setObject(3,match); q.setInt(4,duration); q.setObject(5,replacing);
                try(var r=q.executeQuery()){while(r.next())busy.add(r.getTimestamp(1).toInstant().toString());}
            }
            return new Schedule(List.copyOf(games),available,List.copyOf(busy));
        });
    }

    public Game propose(UUID actor, UUID match, UUID id, Instant start, int minutes, String court){
        return propose(actor,match,id,start,minutes,court,null);
    }

    public Game propose(UUID actor, UUID match, UUID id, Instant start, int minutes, String court,UUID replacing){
        if(id==null || court==null || court.isBlank() || court.indexOf(0)>=0 || court.codePointCount(0,court.length())>120)
            throw new SwipeFailure("invalid_input");
        return threads.transaction(actor,match,true,c->{
            var existing=find(c,match,id);
            if(existing!=null){
                if(!Objects.equals(existing.replacesGameId(),replacing) || !existing.fromMe() || !existing.startsAt().equals(start) || existing.durationMinutes()!=minutes
                    || !existing.court().equals(court))throw new SwipeFailure("idempotency_conflict");
                return existing;
            }
            if(replacing!=null){
                Game original=find(c,match,replacing);
                if(original==null)throw new SwipeFailure("match_not_found");
                if(!original.status().equals("confirmed"))throw new SwipeFailure("game_closed");
            }
            if(!free(c,match,start,minutes,replacing))throw new SwipeFailure("game_busy");
            try(var q=c.prepareStatement("""
                    INSERT INTO app.singles_game(match_id,game_id,starts_at,duration_minutes,court,replaces_game_id) VALUES(?,?,?,?,?,?)
                    """)){
                q.setObject(1,match); q.setObject(2,id); q.setTimestamp(3,Timestamp.from(start));
                q.setInt(4,minutes); q.setString(5,court); q.setObject(6,replacing);
                q.executeUpdate();
            }catch(SQLException failure){
                if("23505".equals(failure.getSQLState()) || "P1501".equals(failure.getSQLState()))throw new SwipeFailure("game_closed");
                throw failure;
            }
            return find(c,match,id);
        });
    }

    public Game cancel(UUID actor,UUID match,UUID id){
        return threads.transaction(actor,match,true,c->{
            Game game=find(c,match,id);
            if(game==null)throw new SwipeFailure("match_not_found");
            if("cancelled".equals(game.status()))return game;
            try(var q=c.prepareStatement("UPDATE app.singles_game SET status='cancelled' WHERE match_id=? AND game_id=? AND status='confirmed'")){
                q.setObject(1,match); q.setObject(2,id);
                if(q.executeUpdate()!=1)throw new SwipeFailure("game_closed");
            }
            return find(c,match,id);
        });
    }

    public Game respond(UUID actor, UUID match, UUID id, boolean accept){
        return threads.transaction(actor,match,true,c->{
            var existing=find(c,match,id);
            if(existing==null || existing.fromMe())throw new SwipeFailure("match_not_found");
            String status=accept?"confirmed":"declined";
            if(status.equals(existing.status()))return existing;
            try(var q=c.prepareStatement("UPDATE app.singles_game SET status=? WHERE match_id=? AND game_id=?")){
                q.setString(1,status);q.setObject(2,match);q.setObject(3,id);
                if(q.executeUpdate()!=1)throw new SwipeFailure("game_closed");
            }catch(SQLException failure){
                if("23505".equals(failure.getSQLState()))throw new SwipeFailure("game_busy");
                if("P1501".equals(failure.getSQLState()))throw new SwipeFailure("game_closed");
                throw failure;
            }
            return find(c,match,id);
        });
    }
}
