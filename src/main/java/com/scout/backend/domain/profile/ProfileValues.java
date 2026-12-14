package com.scout.backend.domain.profile;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.*;
import com.scout.backend.domain.availability.WeeklyAvailability;
import java.time.ZoneId;
import java.util.*;

/** Canonical private-state serialization used for persistence and HTTP, never credentials. */
public final class ProfileValues {
    private static final ObjectMapper JSON=new ObjectMapper();
    private ProfileValues() {}
    public static ObjectNode wire(ProfileDraft draft) {
        ObjectNode value=JSON.createObjectNode();
        value.put("firstName",draft.firstName());
        if(draft.age()==null)value.putNull("age");else value.put("age",draft.age());
        value.put("sportId",draft.sportId());value.put("bio",draft.bio());value.put("skill",draft.skill());value.put("intensity",draft.intensity());
        var photos=value.putArray("photoIds");draft.photoIds().forEach(id->photos.add(id.toString()));
        var intents=value.putArray("intents");draft.intents().stream().sorted().forEach(intents::add);
        if(draft.location()==null)value.putNull("location");else value.set("location",JSON.valueToTree(draft.location()));
        if(draft.availability()==null)value.putNull("availability");else {
            var schedule=value.putObject("availability");schedule.put("timeZone",draft.availability().zone().getId());
            var days=schedule.putArray("days");
            for(int day=1;day<=7;day++) {
                var item=days.addObject();item.put("day",day);var ranges=item.putArray("ranges");
                for(var range:draft.availability().windows())if(range.day()==day)
                    ranges.addObject().put("startMinute",range.startMinute()).put("endMinute",range.endMinute()).put("endsNextDay",false);
            }
        }
        return value;
    }
    private static String optional(JsonNode n,String key){return n.path(key).isNull()?null:n.path(key).asText();}
    public static ProfileDraft read(JsonNode n) {
        var photos=new ArrayList<UUID>();n.path("photoIds").forEach(v->photos.add(UUID.fromString(v.asText())));
        var intents=new HashSet<String>();n.path("intents").forEach(v->{if(!intents.add(v.asText()))throw new IllegalArgumentException("Duplicate intent");});
        ProfileDraft.Location location=null;
        if(!n.path("location").isNull()) {var l=n.path("location");location=new ProfileDraft.Location(l.path("latitude").asDouble(),l.path("longitude").asDouble(),l.path("radiusMiles").asInt());}
        WeeklyAvailability availability=null;
        if(!n.path("availability").isNull()) {
            var a=n.path("availability");var windows=new ArrayList<WeeklyAvailability.Window>();var days=new HashSet<Integer>();
            for(var day:a.path("days")) {
                int number=day.path("day").asInt();if(!days.add(number))throw new IllegalArgumentException("Duplicate day");
                for(var range:day.path("ranges"))windows.add(new WeeklyAvailability.Window(number,range.path("startMinute").asInt(),range.path("endMinute").asInt(),range.path("endsNextDay").asBoolean()));
            }
            if(days.size()!=7)throw new IllegalArgumentException("Seven days required");
            availability=new WeeklyAvailability(ZoneId.of(a.path("timeZone").asText()),windows);
        }
        return new ProfileDraft(optional(n,"firstName"),n.path("age").isNull()?null:n.path("age").asInt(),optional(n,"sportId"),photos,n.path("bio").asText(),optional(n,"skill"),optional(n,"intensity"),intents,location,availability);
    }
}
