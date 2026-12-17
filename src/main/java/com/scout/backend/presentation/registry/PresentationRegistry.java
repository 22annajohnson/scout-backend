package com.scout.backend.presentation.registry;

import com.fasterxml.jackson.databind.JsonNode;
import com.networknt.schema.*;
import java.io.IOException;
import java.util.*;

/** Shared presentation validation. Resource authorization remains with the endpoint/domain. */
public final class PresentationRegistry {
    public static final String VERSION = "presentation-tree-v1";
    private static final Map<String,String> FILES=Map.of(
        "auth-recovery-v1","screen", "onboarding-v2","response", "swipe-v1","response", "match-inbox-v1","response", "profile-builder-v1","response");
    private final Map<String,JsonSchema> schemas;
    private static PresentationRegistry instance;

    /** Called at contract construction. Publish only after every validator is initialized. */
    public static synchronized PresentationRegistry shared() throws IOException {
        if (instance == null) instance = new PresentationRegistry();
        return instance;
    }

    private PresentationRegistry() throws IOException {
        var loaded=new HashMap<String,JsonSchema>();
        for(var entry:FILES.entrySet()) {
            if (entry.getKey().equals("swipe-v1") || entry.getKey().equals("match-inbox-v1")) continue; // Output schema is tested outside the service.
            String path="/contracts/presentation-tree-v1/contexts/"+entry.getKey()+"/"+entry.getValue()+".schema.json";
            try(var input=getClass().getResourceAsStream(path)) {
                if(input==null)throw new IOException("Missing generated presentation context");
                var schema = JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V202012).getSchema(input);
                schema.initializeValidators();
                loaded.put(entry.getKey(), schema);
            }
        }
        schemas=Map.copyOf(loaded);
    }
    public static boolean negotiated(String header,String capability) {
        if(header==null)return false;
        if(!VERSION.equals(header)||capability==null||(!FILES.containsKey(capability) && !"messages-v1".equals(capability)))throw new IllegalArgumentException("Unsupported component registry");
        return true;
    }
    public JsonSchema schema(String capability) {
        var schema=schemas.get(capability);
        if(schema==null)throw new IllegalArgumentException("Unsupported component context");
        return schema;
    }
    public void validate(String capability,JsonNode response) {
        if(!schema(capability).validate(response).isEmpty())throw new IllegalArgumentException("Invalid shared presentation");
        documents(response);
    }
    private void documents(JsonNode value) {
        if(value.isObject()&&value.has("template")&&value.has("components")) {
            walk(value.path("components").get(0),1,new HashSet<>());return;
        }
        for(var child:value)documents(child);
    }
    public void validateNodes(JsonNode header, JsonNode empty) {
        var ids = new HashSet<String>();
        walk(header,1,ids);
        walk(empty,1,ids);
    }

    private void walk(JsonNode node,int depth,Set<String> ids) {
        if(depth>6||!ids.add(node.path("id").asText())||ids.size()>100)throw new IllegalArgumentException("Invalid shared tree bounds");
        var parameters=node.path("parameters");
        if(node.path("item").asText().equals("AuthProgress")&&parameters.path("current").asInt()>parameters.path("total").asInt())
            throw new IllegalArgumentException("Invalid shared progress");
        for(String collection:List.of("items","rows","traits")) {
            var unique=new HashSet<String>();
            for(var entry:parameters.path(collection))if(!unique.add(entry.path(collection.equals("traits")?"label":"id").asText()))
                throw new IllegalArgumentException("Duplicate shared entry");
        }
        for(var child:node.path("components"))walk(child,depth+1,ids);
    }
}
