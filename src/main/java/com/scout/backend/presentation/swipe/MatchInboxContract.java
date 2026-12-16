package com.scout.backend.presentation.swipe;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.*;
import com.networknt.schema.*;
import com.scout.backend.domain.swipe.*;
import java.io.IOException;
import java.util.*;

public final class MatchInboxContract {
    private final ObjectMapper mapper=new ObjectMapper().enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
        .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    private final JsonSchema schema;
    private final com.scout.backend.presentation.registry.PresentationRegistry registry=com.scout.backend.presentation.registry.PresentationRegistry.shared();
    public MatchInboxContract()throws IOException{
        try(var in=getClass().getResourceAsStream("/contracts/match-inbox-v1/response.schema.json")){
            if(in==null)throw new IOException("Missing inbox schema");
            schema=JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V202012).getSchema(in);
        }
    }
    public MatchInboxRepository.Ack ack(String body){
        try{
            if(body.length()>128)throw new IllegalArgumentException();
            var value=mapper.readTree(body);
            if(value==null||!value.isObject()||value.size()!=1||!value.path("kind").isTextual())throw new IllegalArgumentException();
            return MatchInboxRepository.Ack.valueOf(value.path("kind").asText());
        }catch(IOException|IllegalArgumentException failure){throw new SwipeFailure("invalid_input");}
    }
    public String response(Object body){return response(body,false);}
    public String response(Object body,boolean shared){
        var tree=mapper.valueToTree(body);validate(tree,shared);
        try{
            String json=mapper.writeValueAsString(tree);
            if(json.getBytes(java.nio.charset.StandardCharsets.UTF_8).length>262144)throw new IllegalArgumentException("Inbox response too large");
            return json;
        }catch(IOException failure){throw new IllegalStateException(failure);}
    }
    public void validate(JsonNode tree){validate(tree,false);}
    public void validate(JsonNode tree,boolean shared){
        if(shared)registry.validate("match-inbox-v1",tree);
        if(!shared&&!schema.validate(tree).isEmpty())throw new IllegalArgumentException("Invalid match inbox response");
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
