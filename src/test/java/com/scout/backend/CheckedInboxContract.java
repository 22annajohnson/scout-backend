package com.scout.backend;

import com.scout.backend.presentation.swipe.MatchInboxContract;

import com.fasterxml.jackson.databind.*;
import com.networknt.schema.*;
import java.io.IOException;
import java.util.*;

final class CheckedInboxContract {
    private final ObjectMapper mapper=new ObjectMapper();
    private final MatchInboxContract runtime=new MatchInboxContract();
    private static final JsonSchema BASE=load(""), SHARED=load("presentation-tree-v1/contexts/");
    private static JsonSchema load(String prefix){
        return JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V202012).getSchema(
            CheckedInboxContract.class.getResourceAsStream("/contracts/"+prefix+"match-inbox-v1/response.schema.json"));
    }
    String response(Object body)throws IOException{return response(body,false);}
    String response(Object body,boolean shared)throws IOException{
        byte[] bytes=runtime.encode(body,shared);
        validate(mapper.readTree(bytes),shared);
        return new String(bytes,java.nio.charset.StandardCharsets.UTF_8);
    }
    void validate(JsonNode tree){validate(tree,false);}
    void validate(JsonNode tree,boolean shared){
        if(!(shared?SHARED:BASE).validate(tree).isEmpty())throw new IllegalArgumentException("Invalid match inbox response");
        var result=tree.path("result");var events=new HashMap<String,JsonNode>();
        for(String group:List.of("events","notifications")){
            var groupIds=new HashSet<String>();
            for(var event:result.path(group)){
                validateEvent(event);
                String id=event.path("eventId").asText();
                if(!groupIds.add(id)||events.containsKey(id)&&!events.get(id).equals(event))throw new IllegalArgumentException("Inconsistent match events");
                if(group.equals("notifications")&&!event.path("bannerPending").asBoolean())throw new IllegalArgumentException("Notification is not pending");
                events.put(id,event);
            }
        }
        if(result.has("event"))validateEvent(result.path("event"));
        if(result.has("screen")){
            if(!result.path("nextCursor").isNull()&&(result.path("events").size()!=20
                    ||!result.path("nextCursor").equals(result.path("events").get(19).path("eventId"))))
                throw new IllegalArgumentException("Invalid inbox cursor");
            var rowEvents=new HashSet<String>();for(var event:result.path("events"))rowEvents.add(event.path("eventId").asText());
            var rows=new HashSet<String>();var ids=new HashSet<String>();var counts=new HashMap<String,Integer>();
            walk(result.path("screen").path("components").get(0),1,ids,counts,rowEvents,rows);
            if(counts.getOrDefault("MatchInboxHeader",0)>1)throw new IllegalArgumentException("Duplicate inbox header");
        }
    }
    private void validateEvent(JsonNode event){
        if(event.path("bannerPending").asBoolean()==event.path("banner").isNull()
                ||event.path("bannerPending").asBoolean()&&event.path("celebrationPending").asBoolean()
                ||!event.path("available").asBoolean()&&(!event.path("photoId").isNull()||event.path("celebrationPending").asBoolean()))
            throw new IllegalArgumentException("Invalid event state");
        try{java.time.Instant.parse(event.path("createdAt").asText());}catch(Exception failure){throw new IllegalArgumentException("Invalid event date");}
    }
    private void walk(JsonNode node,int depth,Set<String> ids,Map<String,Integer> counts,Set<String> events,Set<String> rows){
        if(depth>6||!ids.add(node.path("id").asText())||ids.size()>100)throw new IllegalArgumentException("Invalid inbox tree");
        String item=node.path("item").asText();counts.merge(item,1,Integer::sum);
        if(item.equals("MatchRow")){
            String event=node.path("parameters").path("eventId").asText();
            if(!events.contains(event)||!rows.add(event)||!event.equals(node.path("parameters").path("action").path("eventId").asText()))
                throw new IllegalArgumentException("Invalid inbox row binding");
        }
        for(var child:node.path("components"))walk(child,depth+1,ids,counts,events,rows);
    }
}
