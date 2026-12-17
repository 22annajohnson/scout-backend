package com.scout.backend.presentation.swipe;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.json.JsonWriteFeature;
import com.fasterxml.jackson.databind.*;
import com.scout.backend.domain.swipe.SwipeFailure;
import com.scout.backend.infrastructure.swipe.JdbcConversationRepository.*;
import com.scout.backend.presentation.registry.PresentationRegistry;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.*;

public final class MessageContract {
    private final ObjectMapper json = new ObjectMapper().enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
        .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
        .enable(JsonWriteFeature.COMBINE_UNICODE_SURROGATES_IN_UTF8.mappedFeature());
    private final PresentationRegistry registry;

    public MessageContract() throws IOException { registry = PresentationRegistry.shared(); }

    private static void require(boolean condition) {
        if (!condition) throw new SwipeFailure("storage_unavailable");
    }

    private static boolean sequenceValid(long value) {
        return value > 0 && value <= 9007199254740991L;
    }

    static SwipeFailure invalid() { return new SwipeFailure("invalid_input"); }

    public UUID id(String value) {
        if (!value.matches("[a-f0-9]{8}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{12}")) throw invalid();
        return UUID.fromString(value);
    }

    public long sequence(String text) {
        if (!text.matches("[1-9][0-9]{0,15}")) throw invalid();
        long number = Long.parseLong(text);
        if (number > 9007199254740991L) throw invalid();
        return number;
    }

    public JsonNode request(String body, boolean read) {
        if (body.length() > 25000) throw invalid();
        try {
            var value = json.readTree(body);
            if (!value.isObject()) throw invalid();
            if (read) {
                if (value.size()!=1 || !value.path("throughSequence").isIntegralNumber()) throw invalid();
                sequence(value.path("throughSequence").asText());
            } else {
                if (value.size()!=2 || !value.path("text").isTextual()) throw invalid();
                id(value.path("clientMessageId").asText());
                String text = value.get("text").textValue();
                if (text.isBlank() || text.indexOf(0)>=0 || text.codePointCount(0,text.length())>2000
                        || !StandardCharsets.UTF_8.newEncoder().canEncode(text)) throw invalid();
            }
            return value;
        } catch (IOException failure) { throw invalid(); }
    }

    public Object message(Message message) {
        require(sequenceValid(message.sequence()) && message.text().codePointCount(0,message.text().length()) <= 2000
            && !message.text().isBlank());
        return Map.of("clientMessageId",message.clientMessageId(),"sequence",message.sequence(),
            "fromMe",message.fromMe(),"text",message.text(),"sentAt",message.sentAt().toString());
    }

    private Object text(String id, String role, String value, String color) {
        return Map.of("item","Text","id",id,"version",1,"parameters",Map.of("role",role,"text",value),
            "presentation",Map.of("foreground",color));
    }

    static final Map<String,String> COPY = Map.of(
        "earlierMessages","Earlier messages",
        "today","Today",
        "sendFailedRetry","Message failed to send. Tap to retry.",
        "placeholder","Write a message…",
        "sendLabel","Send message",
        "tooLong","Keep your message to 2,000 characters or fewer.",
        "photosDisabled","Photo sharing is unavailable.",
        "loadFailedRetry","Messages couldn’t load. Tap to retry.",
        "unavailable","This conversation is no longer available.",
        "backLabel","Back to Messages");

    public Map<String,Object> history(History page) {
        require(page.messages().size() <= 30 && page.peerName().codePointCount(0,page.peerName().length()) <= 80
            && !page.peerName().isEmpty() && (page.readThrough() == 0 || sequenceValid(page.readThrough())));
        require(page.nextBefore() == null || (page.messages().size() == 30
            && page.nextBefore() == page.messages().getFirst().sequence()));
        var result = new LinkedHashMap<String,Object>();
        result.put("copy",COPY);
        result.put("messages",page.messages().stream().map(this::message).toList());
        result.put("nextBefore",page.nextBefore());
        result.put("readThrough",page.readThrough());
        result.put("header",Map.of("item","ConversationHeader","id","thread.header","version",1,
            "parameters",Map.of("name",page.peerName(),"subtitle","Pickleball match","backLabel",COPY.get("backLabel"),
                "showAvatar",true,"showSafety",false)));
        result.put("emptyState",Map.of("item","Stack","id","thread.empty","version",1,
            "parameters",Map.of("spacing","regular"),"components",List.of(
                text("thread.category","caption","NEW MATCH","accent.mint"),
                text("thread.title","headline","You matched with "+page.peerName(),"text.primary"),
                text("thread.prompt","body","Ask when they’re free to play.","text.secondary"))));
        registry.validateNodes(json.valueToTree(result.get("header")),json.valueToTree(result.get("emptyState")));
        return result;
    }

    // Only server-composed fields reach this path. CI validates the generated schema.
    public byte[] response(Object body) {
        try {
            byte[] bytes = json.writeValueAsBytes(body);
            require(bytes.length <= 524288);
            return bytes;
        } catch (IOException failure) {
            throw new SwipeFailure("storage_unavailable");
        }
    }
}
