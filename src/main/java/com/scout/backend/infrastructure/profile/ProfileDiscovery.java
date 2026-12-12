package com.scout.backend.infrastructure.profile;
import com.scout.backend.domain.profile.*;
import com.scout.backend.domain.swipe.*;
import com.scout.backend.domain.swipe.SwipeRepository.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.*;
import java.time.*;
import java.util.*;

/** Production eligibility policy; used inside the existing swipe transaction before a new action. */
public final class ProfileDiscovery {
    private final ObjectMapper json=new ObjectMapper();
    private final Clock clock;
    private final boolean developmentPlayers;
    public ProfileDiscovery(){this(Clock.systemUTC(),false);}
    public ProfileDiscovery(Clock clock){this(clock,false);}
    public ProfileDiscovery(Clock clock,boolean developmentPlayers){this.clock=clock;this.developmentPlayers=developmentPlayers;}
    public List<Candidate> candidates(Connection c,UUID actor)throws SQLException{return candidates(c,actor,null);}
    public void authorize(Connection c,UUID actor,UUID candidate)throws SQLException {
        try(var r=c.createStatement().executeQuery("SELECT app.profile_can_swipe()")){r.next();if(!r.getBoolean(1))throw new SwipeFailure("profile_required");}
        if(candidates(c,actor,candidate).isEmpty())throw new SwipeFailure("candidate_unavailable");
    }
    private ProfileDraft viewer(Connection c,UUID actor)throws SQLException {
        try(var q=c.prepareStatement("SELECT snapshot::text FROM app.player_profile_publication WHERE user_id=? UNION ALL SELECT draft::text FROM app.player_profile_draft WHERE user_id=? LIMIT 1")) {
            q.setObject(1,actor);q.setObject(2,actor);try(var r=q.executeQuery()){if(r.next())return parse(r.getString(1));}
        }
        try(var q=c.prepareStatement("SELECT first_name,age,sport_id,latitude,longitude FROM app.starter_profile WHERE user_id=?")) {
            q.setObject(1,actor);try(var r=q.executeQuery()){if(r.next()){
                Double lat=(Double)r.getObject(4),lon=(Double)r.getObject(5);
                return new ProfileDraft(r.getString(1),r.getInt(2),r.getString(3),List.of(),"",null,null,Set.of(),lat==null||lon==null?null:new ProfileDraft.Location(lat,lon,25),null);
            }}
        }throw new SwipeFailure("onboarding_required");
    }
    private ProfileDraft parse(String value) {try{return ProfileValues.read(json.readTree(value));}catch(Exception invalid){throw new SwipeFailure("storage_unavailable");}}
    private List<Candidate> candidates(Connection c,UUID actor,UUID candidate)throws SQLException {
        var viewer=viewer(c,actor);if(viewer.location()==null)return List.of();var point=viewer.location();
        var result=new ArrayList<Candidate>();
        try(var q=c.prepareStatement("""
            WITH nearby AS (
                SELECT p.*,6371.0088*2*asin(sqrt(least(1.0,greatest(0.0,
                    power(sin(radians((p.profile_data#>>'{location,latitude}')::double precision-?)/2),2)
                    +cos(radians(?))*cos(radians((p.profile_data#>>'{location,latitude}')::double precision))
                    *power(sin(radians((p.profile_data#>>'{location,longitude}')::double precision-?)/2),2))))) distance
                FROM app.swipe_profile p
                WHERE p.profile_data IS NOT NULL AND p.sport_id=? AND (NOT p.development_profile OR %s)
                AND (?::uuid IS NULL OR p.candidate_id=?)
                AND EXISTS(SELECT 1 FROM app.swipe_photo f WHERE f.candidate_id=p.candidate_id)
                AND NOT EXISTS(SELECT 1 FROM app.swipe_action a WHERE a.user_id=? AND a.candidate_id=p.candidate_id)
            )
            SELECT candidate_id,name,age,introduction,development_profile,profile_data::text,distance,
                EXISTS(SELECT 1 FROM app.swipe_like l WHERE l.sender_user_id=nearby.user_id AND l.recipient_user_id=?)
            FROM nearby WHERE distance<=? ORDER BY distance,candidate_id LIMIT 10
            """.formatted(developmentPlayers?"true":"false"))) {
            q.setDouble(1,point.latitude());q.setDouble(2,point.latitude());q.setDouble(3,point.longitude());q.setString(4,viewer.sportId());q.setObject(5,candidate);q.setObject(6,candidate);q.setObject(7,actor);q.setObject(8,actor);q.setInt(9,point.radiusKm());
            try(var r=q.executeQuery()){while(r.next()){
                UUID id=r.getObject(1,UUID.class);var profile=parse(r.getString(6));
                if(!profile.complete())continue;
                var photos=new ArrayList<Photo>();try(var f=c.prepareStatement("SELECT photo_id,accessibility_label FROM app.swipe_photo WHERE candidate_id=? ORDER BY position")){f.setObject(1,id);try(var p=f.executeQuery()){while(p.next())photos.add(new Photo(p.getObject(1,UUID.class),p.getString(2)));}}
                var overlap=viewer.availability()==null?List.<com.scout.backend.domain.availability.WeeklyAvailability.Interval>of():viewer.availability().overlap(profile.availability(),clock.instant());
                result.add(new Candidate(id,r.getString(2),r.getInt(3),r.getString(4),"Pickleball",r.getBoolean(5),photos,r.getBoolean(8),new ProfileDetails(profile,r.getDouble(7),overlap,viewer.availability()==null?null:viewer.availability().zone())));
            }}
        }return List.copyOf(result);
    }
}
