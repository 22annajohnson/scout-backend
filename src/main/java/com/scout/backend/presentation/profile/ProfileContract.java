package com.scout.backend.presentation.profile;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.*;
import com.networknt.schema.*;
import com.scout.backend.presentation.registry.PresentationRegistry;
import java.io.IOException;
import java.util.*;

public final class ProfileContract {
    private final ObjectMapper json=new ObjectMapper().enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION);
    private final PresentationRegistry registry=new PresentationRegistry();
    private final JsonSchema action;
    public ProfileContract()throws IOException {
        try(var input=getClass().getResourceAsStream("/contracts/profile-builder-v1/action.schema.json")) {
            if(input==null)throw new IOException("Missing profile action schema");
            action=JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V202012).getSchema(input);
        }
    }
    public JsonNode radius(byte[] bytes) throws IOException {
        if (bytes.length > 1024) throw new IllegalArgumentException();
        JsonNode value = json.reader().with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).readTree(bytes);
        if (!(value instanceof com.fasterxml.jackson.databind.node.ObjectNode node) || node.size()!=3
                || !node.path("idempotencyKey").isTextual()
                || !UUID.fromString(node.path("idempotencyKey").textValue()).toString().equalsIgnoreCase(node.path("idempotencyKey").textValue())
                || !node.path("expectedRevision").isIntegralNumber() || !node.path("expectedRevision").canConvertToLong()
                || node.path("expectedRevision").asLong()<0 || node.path("expectedRevision").asLong()>9007199254740991L
                || !node.path("radiusMiles").isInt() || node.path("radiusMiles").asInt()<1 || node.path("radiusMiles").asInt()>62)
            throw new IllegalArgumentException();
        return node.put("operation","saveRadius");
    }
    public static JsonNode mobileDraft(com.scout.backend.domain.profile.ProfileDraft draft) {
        var value = com.scout.backend.domain.profile.ProfileValues.wire(draft);
        if (value.get("location") instanceof com.fasterxml.jackson.databind.node.ObjectNode location) {
            int km = location.remove("radiusKm").intValue();
            location.put("radiusMiles", Math.max(1, (int)Math.round(km / 1.609344)));
        }
        return value;
    }
    private JsonNode storageUnits(JsonNode value) {
        if (value.get("location") instanceof com.fasterxml.jackson.databind.node.ObjectNode location) {
            int miles = location.remove("radiusMiles").intValue();
            location.put("radiusKm", (int)Math.round(miles * 1.609344));
        }
        return value;
    }
    public JsonNode command(String body) {
        try {
            if(body.getBytes(java.nio.charset.StandardCharsets.UTF_8).length>32768)throw new IllegalArgumentException("Profile action too large");
            var value=json.readTree(body);
            if(value==null||!action.validate(value).isEmpty())throw new IllegalArgumentException("Invalid profile action");
            return storageUnits(value);

        }catch(IOException e){throw new IllegalArgumentException("Invalid profile JSON",e);}
    }
    public String response(Object value) {
        JsonNode tree=json.valueToTree(value);validate(tree);
        try {
            String result=json.writeValueAsString(tree);
            if(result.getBytes(java.nio.charset.StandardCharsets.UTF_8).length>1048576)throw new IllegalArgumentException("Profile response too large");
            return result;
        }catch(IOException e){throw new IllegalStateException(e);}
    }
    public void validate(JsonNode tree) {
        registry.validate("profile-builder-v1",tree);
        if(!tree.has("result"))return;
        var state=tree.path("result");
        if(state.path("canSwipe").asBoolean()&&!state.path("published").asBoolean()
                ||state.path("published").asBoolean()&&!state.path("onboardingCompleted").asBoolean())throw new IllegalArgumentException("Invalid publication state");
        var screens=state.path("screens");
        for(String section:List.of("overview","basics","photosBio","game","location","availability"))document(screens.path(section),section,null);
        var days=new HashSet<Integer>();
        for(var day:screens.path("days")) {
            int value=day.path("day").asInt();if(!days.add(value))throw new IllegalArgumentException("Duplicate day document");
            document(day.path("screen"),"availability",value);
        }
        var draft=state.path("draft");
        if(!mobileDraft(com.scout.backend.domain.profile.ProfileValues.read(storageUnits(draft.deepCopy()))).equals(draft))
            throw new IllegalArgumentException("Noncanonical profile draft");
    }
    private void document(JsonNode document,String section,Integer day) {
        var root=document.path("components").get(0);
        if(!section.equals(root.path("parameters").path("section").asText()))throw new IllegalArgumentException("Wrong profile section");
        var counts=new HashMap<String,Integer>();var dayRows=new HashSet<Integer>();
        walk(root,section,day,1,counts,dayRows);
    }
    private void operation(JsonNode value,String expected) {
        if(!expected.equals(value.path("operation").asText()))throw new IllegalArgumentException("Wrong bound action");
    }
    private void walk(JsonNode node,String section,Integer day,int depth,Map<String,Integer> counts,Set<Integer> rows) {
        String item=node.path("item").asText();var p=node.path("parameters");
        counts.merge(item,1,Integer::sum);
        if(item.equals("ProfileNavigation")) {
            if(depth!=2||counts.get(item)>1||!Set.of("profile.close","profile.back").contains(p.path("action").path("operation").asText()))throw new IllegalArgumentException("Invalid profile navigation");
        }
        if(Set.of("ProfilePhotoManager","ProfileLocation","AvailabilityTimeZone").contains(item)&&counts.get(item)>1)throw new IllegalArgumentException("Duplicate bound control");
        if(item.equals("ProfileTextInput")) {
            String binding=p.path("binding").asText();
            if(day!=null||!section.equals(binding.equals("bio")?"photosBio":"basics")||p.path("multiline").asBoolean()!=binding.equals("bio")||counts.merge("binding."+binding,1,Integer::sum)>1)throw new IllegalArgumentException("Invalid text binding");
        }
        if(item.equals("ProfilePhotoManager")&&(day!=null||!section.equals("photosBio")))throw new IllegalArgumentException("Invalid photo binding");
        if(item.equals("ProfileLocation")&&(day!=null||!section.equals("location")))throw new IllegalArgumentException("Invalid location binding");
        if(item.equals("AvailabilityTimeZone")&&(day!=null||!section.equals("availability")))throw new IllegalArgumentException("Invalid zone binding");
        if(item.equals("ProfileCompletion")&&p.path("current").asInt()>p.path("total").asInt())throw new IllegalArgumentException("Invalid profile progress");
        if(item.equals("ProfileSectionRow"))operation(p.path("action"),"profile.editSection");
        if(item.equals("ProfilePhotoManager"))for(String action:List.of("choose","replace","remove","makeMain"))operation(p.path(action).path("action"),"profile."+Map.of("choose","choosePhoto","replace","replacePhoto","remove","removePhoto","makeMain","makeMain").get(action));
        if(item.equals("ProfileLocation"))operation(p.path("useLocation").path("action"),"profile.useLocation");
        if(item.equals("AvailabilityTimeZone"))operation(p.path("action"),"profile.chooseTimeZone");
        if(item.equals("ProfileChoiceGroup")) {
            String binding=p.path("binding").asText();Set<String> allowed=switch(binding){case "skill"->com.scout.backend.domain.profile.ProfileDraft.SKILLS;case "intensity"->com.scout.backend.domain.profile.ProfileDraft.INTENSITIES;case "intents"->com.scout.backend.domain.profile.ProfileDraft.INTENTS;default->Set.of("pickleball");};
            if(day!=null||!section.equals(binding.equals("sportId")?"basics":"game")||counts.merge("binding."+binding,1,Integer::sum)>1)throw new IllegalArgumentException("Invalid choice binding");
            var ids=new HashSet<String>();for(var option:p.path("options"))if(!allowed.contains(option.path("id").asText())||!ids.add(option.path("id").asText()))throw new IllegalArgumentException("Invalid profile choice");
            if(p.path("multiple").asBoolean()!=binding.equals("intents"))throw new IllegalArgumentException("Invalid selection mode");
        }
        if(item.equals("AvailabilityDayRow")) {
            int bound=p.path("binding").path("day").asInt();
            if(day!=null||!section.equals("availability")||!rows.add(bound)||p.path("action").path("day").asInt()!=bound)throw new IllegalArgumentException("Invalid day row");
            operation(p.path("action"),"profile.editDay");
        }
        if(item.equals("AvailabilityRangeEditor")) {
            if(day==null||counts.get(item)>1||p.path("binding").path("day").asInt()!=day)throw new IllegalArgumentException("Invalid day editor");
            operation(p.path("add").path("action"),"profile.addRange");operation(p.path("remove").path("action"),"profile.removeRange");
        }
        if(item.equals("AvailabilityRangeBar")) {
            if(p.has("binding")&&(day==null||p.path("binding").path("day").asInt()!=day)||day!=null&&!p.has("binding"))throw new IllegalArgumentException("Invalid range binding");
            var segmentIds=new HashSet<String>();for(var segment:p.path("segments"))if(!segmentIds.add(segment.path("id").asText())||segment.path("startMinute").asInt()>=segment.path("endMinute").asInt())throw new IllegalArgumentException("Invalid range segment");
        }
        actions(p,section,day);
        for(var child:node.path("components"))walk(child,section,day,depth+1,counts,rows);
    }
    private void actions(JsonNode value,String section,Integer day) {
        if(value.isObject()&&value.has("kind")&&value.has("operation")) {
            String op=value.path("operation").asText();
            if(day!=null&&(op.equals("profile.publish")||op.equals("profile.saveSection")))throw new IllegalArgumentException("Day editor cannot publish");
            if(op.equals("profile.saveSection")&&(section.equals("overview")||!section.equals(value.path("section").asText())))throw new IllegalArgumentException("Wrong save section");
            if(op.equals("profile.useLocation")&&(day!=null||!section.equals("location")))throw new IllegalArgumentException("Invalid location action");
            if(Set.of("profile.choosePhoto","profile.replacePhoto","profile.removePhoto","profile.makeMain").contains(op)&&(day!=null||!section.equals("photosBio")))throw new IllegalArgumentException("Invalid photo action");
            if(Set.of("profile.chooseTimeZone","profile.editDay").contains(op)&&(day!=null||!section.equals("availability")))throw new IllegalArgumentException("Invalid weekly action");
            if(Set.of("profile.applyDay","profile.addRange","profile.removeRange").contains(op)&&(day==null||value.path("day").asInt()!=day))throw new IllegalArgumentException("Wrong day action");
        }
        for(var child:value)actions(child,section,day);
    }
}
