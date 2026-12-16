package com.scout.backend.presentation.onboarding;
import com.fasterxml.jackson.databind.*;
import com.networknt.schema.*;
import java.io.IOException;
import java.util.*;
import com.scout.backend.domain.onboarding.*;
import com.scout.backend.presentation.composition.*;

public final class OnboardingContract {
    private final ObjectMapper mapper=new ObjectMapper().enable(com.fasterxml.jackson.core.JsonParser.Feature.STRICT_DUPLICATE_DETECTION);
    private final JsonSchema response,responseV2,action;
    private final com.scout.backend.presentation.registry.PresentationRegistry registry=com.scout.backend.presentation.registry.PresentationRegistry.shared();
    public OnboardingContract() throws IOException {
        response=load("onboarding-v1","response");responseV2=load("onboarding-v2","response");action=load("onboarding-v1","action");
    }
    private JsonSchema load(String capability,String name) throws IOException {
        try(var input=getClass().getResourceAsStream("/contracts/"+capability+"/"+name+".schema.json")) {
            if(input==null) throw new IOException("Missing onboarding schema");
            return JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V202012).getSchema(input);
        }
    }
    public String response(Object value) { return response(value,"onboarding-v1"); }
    public String response(Object value,String capability) {return response(value,capability,false);}
    public String response(Object value,String capability,boolean shared) {
        var tree=mapper.valueToTree(value);validateResponse(tree,capability,shared);
        try{return mapper.writeValueAsString(tree);}catch(IOException error){throw new IllegalStateException(error);}
    }
    public void validateResponse(JsonNode tree) { validateResponse(tree,"onboarding-v1"); }
    public void validateResponse(JsonNode tree,String capability) {validateResponse(tree,capability,false);}
    public void validateResponse(JsonNode tree,String capability,boolean shared) {
        JsonSchema schema=switch(capability){case "onboarding-v1" -> response;case "onboarding-v2" -> responseV2;default -> throw new IllegalArgumentException("Unsupported onboarding capability");};
        if(shared)registry.validate(capability,tree);
        if(!shared&&!schema.validate(tree).isEmpty()) throw new IllegalArgumentException("Invalid onboarding response");
        var doc=tree.path("result").path("screen");
        if(!doc.isMissingNode()) {
            var ids=new HashSet<String>();var counts=new HashMap<String,Integer>();
            walk(doc.path("components").get(0),1,ids,counts);
            if(counts.getOrDefault("ProfileForm",0)>1 || counts.getOrDefault("OnboardingNavigation",0)>1 || counts.getOrDefault("footer",0)>1)
                throw new IllegalArgumentException("Duplicate onboarding singleton");
        }
    }
    private void walk(JsonNode node,int depth,Set<String> ids,Map<String,Integer> counts) {
        if(depth>6 || !ids.add(node.path("id").asText()) || ids.size()>100) throw new IllegalArgumentException("Invalid onboarding tree");
        String item=node.path("item").asText();counts.merge(item,1,Integer::sum);
        if(item.equals("AuthProgress") && node.path("parameters").path("current").asInt()>node.path("parameters").path("total").asInt())
            throw new IllegalArgumentException("Invalid onboarding progress");
        if(node.path("parameters").path("placement").asText().equals("footer")) counts.merge("footer",1,Integer::sum);
        if(item.equals("ProfileForm")) {
            var fields=new HashSet<String>();for(var field:node.path("components")) fields.add(field.path("parameters").path("field").asText());
            if(!fields.equals(Set.of("firstName","age"))) throw new IllegalArgumentException("Invalid profile fields");
        }
        for(var child:node.path("components")) walk(child,depth+1,ids,counts);
    }
    public OnboardingCommand command(String body) {
        try {
            if(body.length()>4096) throw new OnboardingFailure("invalid_input");
            var tree=mapper.readTree(body);
            if(!action.validate(tree).isEmpty()) {
                var fields=new LinkedHashMap<String,String>();var v=tree.path("values");
                if(tree.path("action").asText().equals("saveBasics")) {
                    if(!v.path("firstName").isTextual() || v.path("firstName").asText().isBlank() || v.path("firstName").asText().codePointCount(0,v.path("firstName").asText().length())>80)fields.put("firstName","Enter a name between 1 and 80 characters.");
                    if(!v.path("age").isIntegralNumber() || v.path("age").longValue()<18 || v.path("age").longValue()>150)fields.put("age","Enter an age between 18 and 150.");
                }
                throw new OnboardingFailure("invalid_input",fields);
            }
            var values=tree.path("values");
            return new OnboardingCommand(UUID.fromString(tree.path("idempotencyKey").asText()),tree.path("expectedRevision").longValue(),
                OnboardingCommand.Action.valueOf(tree.path("action").asText()),text(values,"firstName"),values.has("age")?values.path("age").intValue():null,
                text(values,"sportId"),values.has("latitude")?values.path("latitude").doubleValue():null,values.has("longitude")?values.path("longitude").doubleValue():null,
                values.has("photoId")?UUID.fromString(values.path("photoId").asText()):null);
        } catch(IOException | IllegalArgumentException error) { throw new OnboardingFailure("invalid_input"); }
    }
    private String text(JsonNode node,String field){return node.has(field)?node.path(field).asText():null;}
    public Map<String,Object> state(OnboardingState state,String requestId) {return state(state,requestId,"onboarding-v1");}
    public Map<String,Object> state(OnboardingState state,String requestId,String capability) {
        if(!Set.of("onboarding-v1","onboarding-v2").contains(capability))throw new IllegalArgumentException("Unsupported onboarding capability");
        var result=new LinkedHashMap<String,Object>();
        result.put("userId",state.userId());result.put("revision",state.revision());result.put("currentStep",state.stepName());
        result.put("reachedStep",new String[]{"welcome","basics","location","sport","photo","ready"}[state.reachedStep()]);result.put("completed",state.completed());
        result.put("firstName",state.firstName());result.put("age",state.age());result.put("sportId",state.sportId());
        result.put("locationStatus",state.locationStatus());result.put("latitude",state.latitude());result.put("longitude",state.longitude());
        result.put("photoStatus",state.photoStatus());result.put("photoId",state.photoId());result.put("screen",new OnboardingComposer().compose(state,requestId,"onboarding-v2".equals(capability)));
        return Map.of("version",1,"requestId",requestId,"result",result);
    }
}
