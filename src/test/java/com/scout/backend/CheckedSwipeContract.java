package com.scout.backend;

import com.fasterxml.jackson.databind.*;
import com.networknt.schema.*;
import com.scout.backend.domain.swipe.SwipeRepository.*;
import com.scout.backend.presentation.swipe.*;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Validate the actual bytes sent by the service against both published response grammars. */
final class CheckedSwipeContract {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final JsonSchema BASE = load("");
    private static final JsonSchema SHARED = load("presentation-tree-v1/contexts/");
    private final SwipeContract contract;
    CheckedSwipeContract() throws IOException { this(false); }
    CheckedSwipeContract(boolean demo) throws IOException { contract = new SwipeContract(demo); }
    private static JsonSchema load(String prefix) {
        var path = "/contracts/"+prefix+"swipe-v1/response.schema.json";
        return JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V202012)
            .getSchema(CheckedSwipeContract.class.getResourceAsStream(path));
    }
    Object deck(UUID actor,List<Candidate> cards,String id) { return contract.deck(actor,cards,id); }
    Object deck(UUID actor,List<Candidate> cards,String id,boolean week) { return contract.deck(actor,cards,id,week); }
    Object deck(UUID actor,List<Candidate> cards,String id,AvailabilityOverlap.Mode week) { return contract.deck(actor,cards,id,week); }
    Object envelope(String id,Object result) { return contract.envelope(id,result); }
    Command command(String body) { return contract.command(body); }
    String response(Object value) throws IOException { return response(value,false); }
    String response(Object value,boolean shared) throws IOException { return response(value,shared,AvailabilityOverlap.Mode.SHARED); }
    String response(Object value,boolean shared,AvailabilityOverlap.Mode week) throws IOException {
        var bytes = contract.encode(value,shared,week);
        validateResponse(JSON.readTree(bytes),shared,week);
        return new String(bytes,StandardCharsets.UTF_8);
    }
    void validateResponse(JsonNode tree) { validateResponse(tree,false); }
    void validateResponse(JsonNode tree,boolean shared) { validateResponse(tree,shared,AvailabilityOverlap.Mode.SHARED); }
    void validateResponse(JsonNode tree,boolean shared,AvailabilityOverlap.Mode week) {
        if (!(shared?SHARED:BASE).validate(tree).isEmpty()) throw new IllegalArgumentException("Invalid swipe response");
        contract.validateResponse(tree,shared,week);
    }
}
