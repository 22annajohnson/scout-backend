package com.scout.backend.presentation.swipe;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.*;
import com.networknt.schema.*;
import com.scout.backend.domain.swipe.*;
import com.scout.backend.domain.swipe.SwipeRepository.*;
import java.io.IOException;
import java.util.*;

public final class SwipeContract {
    private final ObjectMapper mapper = new ObjectMapper().enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
        .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
        .enable(com.fasterxml.jackson.core.json.JsonWriteFeature.COMBINE_UNICODE_SURROGATES_IN_UTF8.mappedFeature());
    private final JsonSchema action;
    private final boolean demoPreview;
    public SwipeContract() throws IOException { this(false); }
    public SwipeContract(boolean demoPreview) throws IOException {
        this.demoPreview = demoPreview; action = load("action");
    }
    private JsonSchema load(String name) throws IOException {
        try (var input = getClass().getResourceAsStream("/contracts/swipe-v1/" + name + ".schema.json")) {
            if (input == null) throw new IOException("Missing swipe schema");
            return JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V202012).getSchema(input);
        }
    }
    public Command command(String body) {
        try {
            if (body.length() > 1024) throw new SwipeFailure("invalid_input");
            var tree = mapper.readTree(body);
            if (tree == null || !action.validate(tree).isEmpty()) throw new SwipeFailure("invalid_input");
            return new Command(UUID.fromString(tree.path("idempotencyKey").asText()),
                UUID.fromString(tree.path("candidateId").asText()), Decision.valueOf(tree.path("decision").asText()));
        } catch (IOException | IllegalArgumentException failure) { throw new SwipeFailure("invalid_input"); }
    }
    public Object deck(UUID actor, List<Candidate> candidates, String requestId) {
        return deck(actor,candidates,requestId,false);
    }
    public Object deck(UUID actor, List<Candidate> candidates, String requestId, boolean week) {
        return deck(actor,candidates,requestId,week ? AvailabilityOverlap.Mode.SHARED : AvailabilityOverlap.Mode.NONE);
    }
    public Object deck(UUID actor,List<Candidate> candidates,String requestId,AvailabilityOverlap.Mode week) {
        if (candidates.size()>10) throw new IllegalArgumentException("Too many candidates");
        for (var card : candidates) {
            if (card.photos().isEmpty() || card.photos().size()>3) throw new IllegalArgumentException("Invalid gallery size");
            for (var photo : card.photos()) bounded(photo.accessibilityLabel(),240);
            bounded(card.name(),80);
            bounded(card.sportLabel(),80);
            if (card.introduction()!=null) bounded(card.introduction(),240);
            if (card.age()<18 || card.age()>150) throw new IllegalArgumentException("Invalid player age");
        }
        var composer = new SwipeComposer(demoPreview);
        return envelope(requestId, Map.of("userId", actor, "messages", composer.messages(), "candidates", candidates.stream()
            .map(candidate -> Map.of("candidateId", candidate.id(), "incomingLike", candidate.incomingLike(), "screen", composer.compose(candidate, requestId, week), "matchPresentation", composer.matchPresentation(candidate, requestId))).toList()));
    }
    public Object envelope(String requestId, Object result) { return Map.of("version", 1, "requestId", requestId, "result", result); }
    private static void bounded(String text, int limit) {
        if (text==null || text.isEmpty() || text.codePointCount(0,text.length())>limit)
            throw new IllegalArgumentException("Invalid swipe text");
    }

    public byte[] encode(Object value, boolean shared, AvailabilityOverlap.Mode week) {
        var tree = mapper.valueToTree(value);
        validateResponse(tree,shared,week);
        try {
            byte[] bytes = mapper.writeValueAsBytes(tree);
            if (bytes.length > 524288) throw new IllegalArgumentException("Swipe response too large");
            return bytes;
        } catch (IOException failure) { throw new IllegalStateException(failure); }
    }

    public void validateResponse(JsonNode tree,boolean shared,AvailabilityOverlap.Mode week) {
        var result = tree.path("result");
        if (result.path("candidates").size()>10) throw new IllegalArgumentException("Too many candidates");
        if (result.has("decision")) {
            boolean matched = "matched".equals(result.path("matchStatus").asText());
            if (!List.of("like","pass").contains(result.path("decision").asText())
                    || !result.has("matchId") || !"saved".equals(result.path("outcome").asText()) || !result.hasNonNull("userId")
                    || !result.hasNonNull("idempotencyKey") || !result.hasNonNull("candidateId")
                    || matched != result.hasNonNull("matchId")
                    || matched && !"like".equals(result.path("decision").asText())
                    || !matched && !"none".equals(result.path("matchStatus").asText()))
                throw new IllegalArgumentException("Invalid swipe response");
        }
        var candidates = new HashSet<String>();
        for (var candidate : tree.path("result").path("candidates")) {
            String id = candidate.path("candidateId").asText();
            var root = candidate.path("screen").path("components").get(0);
            if (!candidates.add(id) || !id.equals(root.path("parameters").path("candidateId").asText()))
                throw new IllegalArgumentException("Invalid candidate identity");
            var counts = new HashMap<String,Integer>();
            walk(root, 1, new HashSet<>(), counts,week);
            for (String item : (shared?List.of("PhotoGallery"):List.of("PhotoGallery", "ProfileIdentity", "MatchVibe")))
                if (counts.getOrDefault(item, 0) > 1) throw new IllegalArgumentException("Duplicate swipe singleton");
            var match = candidate.path("matchPresentation").path("components").get(0);
            if (!id.equals(match.path("parameters").path("candidateId").asText()))
                throw new IllegalArgumentException("Invalid match identity");
            var matchCounts = new HashMap<String,Integer>();
            walk(match,1,new HashSet<>(),matchCounts,AvailabilityOverlap.Mode.NONE);
            for (String item : List.of("MatchHeader","MatchPortraits","MatchActions"))
                if (matchCounts.getOrDefault(item,0)>1) throw new IllegalArgumentException("Duplicate match singleton");
            if (matchCounts.getOrDefault("MatchHeader",0)+matchCounts.getOrDefault("MatchActions",0)==0)
                throw new IllegalArgumentException("Match dismissal required");
            var photoIds = new HashSet<String>();
            collectGalleryPhotos(root,photoIds);
            validatePortraitPhotos(match,photoIds);
        }
    }
    private void collectGalleryPhotos(JsonNode node, Set<String> photos) {
        if (node.path("item").asText().equals("PhotoGallery"))
            for (var photo : node.path("parameters").path("photos")) photos.add(photo.path("id").asText());
        for (var child : node.path("components")) collectGalleryPhotos(child,photos);
    }
    private void validatePortraitPhotos(JsonNode node, Set<String> photos) {
        if (node.path("item").asText().equals("MatchPortraits") &&
            !photos.contains(node.path("parameters").path("candidatePhotoId").asText()))
            throw new IllegalArgumentException("Invalid match photo");
        for (var child : node.path("components")) validatePortraitPhotos(child,photos);
    }
    private void walk(JsonNode node, int depth, Set<String> ids, Map<String,Integer> counts,AvailabilityOverlap.Mode week) {
        if ("AvailabilityOverlap".equals(node.path("item").asText())) AvailabilityOverlap.validate(node.path("parameters"),week);
        var params = node.path("parameters");
        String type = node.path("item").asText();
        var children = node.path("components");
        if (children.size() > switch(type) {
            case "SwipeCard","MatchScreen" -> 16;
            case "Stack","AuthStack" -> 12;
            case "PhotoGallery" -> 1;
            default -> 0;
        }) throw new IllegalArgumentException("Invalid component count");
        switch (type) {
            case "SwipeCard" -> {
                state(params,"sessionVerified");
                action(params.path("passAction"),"submit","pass");
                action(params.path("likeAction"),"submit","like");
            }
            case "MatchScreen" -> state(params,"matchConfirmed");
            case "MatchHeader" -> action(params.at("/close/action"),"native","swipe.keepSwiping");
            case "MatchActions" -> action(params.at("/primary/action"),"native","swipe.keepSwiping");
            case "Text" -> bounded(params.path("text").asText(null),500);
            case "IconRows" -> {
                for (var row : params.path("rows")) bounded(row.path("detail").asText(null),240);
            }
            case "AuthProgress" -> {
                if (params.path("current").asInt()>params.path("total").asInt())
                    throw new IllegalArgumentException("Invalid progress");
            }
        }
        bounded(node.path("id").asText(null),80);
        if (depth > 6 || !ids.add(node.path("id").asText()) || ids.size() > 100)
            throw new IllegalArgumentException("Invalid swipe tree");
        String item = node.path("item").asText(); counts.merge(item, 1, Integer::sum);
        String collection = switch(item) { case "PhotoGallery" -> "photos"; case "StatGrid" -> "items"; case "IconRows" -> "rows"; default -> "traits"; };
        String key = item.equals("MatchVibe") ? "label" : "id";
        if (params.path(collection).size()>3) throw new IllegalArgumentException("Too many entries");
        var unique = new HashSet<String>();
        for (var entry : node.path("parameters").path(collection))
            if (!unique.add(entry.path(key).asText())) throw new IllegalArgumentException("Duplicate swipe entry");
        for (var child : node.path("components")) walk(child, depth + 1, ids, counts,week);
    }

    private static void action(JsonNode action,String kind,String operation) {
        if (action.size()!=2 || !kind.equals(action.path("kind").asText()) || !operation.equals(action.path("operation").asText()))
            throw new IllegalArgumentException("Invalid swipe action");
    }

    private static void state(JsonNode params,String state) {
        if (!state.equals(params.path("requiredNativeState").asText()))
            throw new IllegalArgumentException("Invalid swipe state");
    }
}
