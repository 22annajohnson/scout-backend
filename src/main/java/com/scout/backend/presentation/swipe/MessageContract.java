package com.scout.backend.presentation.swipe;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.*;
import com.networknt.schema.*;
import com.scout.backend.domain.swipe.SwipeFailure;
import com.scout.backend.infrastructure.swipe.JdbcConversationRepository.*;
import com.scout.backend.presentation.registry.PresentationRegistry;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.*;

public final class MessageContract {
    private final ObjectMapper json = new ObjectMapper().enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
        .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    private final JsonSchema schema;
    private final PresentationRegistry registry = PresentationRegistry.shared();

    public MessageContract() throws IOException {
        try (var input = getClass().getResourceAsStream("/contracts/messages-v1/response.schema.json")) {
            schema = JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V202012).getSchema(input);
        }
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
        return Map.of("clientMessageId",message.clientMessageId(),"sequence",message.sequence(),
            "fromMe",message.fromMe(),"text",message.text(),"sentAt",message.sentAt().toString());
    }

    private Object text(String id, String role, String value, String color) {
        return Map.of("item","Text","id",id,"version",1,"parameters",Map.of("role",role,"text",value),
            "presentation",Map.of("foreground",color));
    }

    public Map<String,Object> history(History page) {
        var result = new LinkedHashMap<String,Object>();
        result.put("messages",page.messages().stream().map(this::message).toList());
        result.put("nextBefore",page.nextBefore());
        result.put("readThrough",page.readThrough());
        result.put("header",Map.of("item","ConversationHeader","id","thread.header","version",1,
            "parameters",Map.of("name",page.peerName(),"subtitle","Pickleball match","backLabel","Back to Messages",
                "showAvatar",true,"showSafety",false)));
        result.put("emptyState",Map.of("item","Stack","id","thread.empty","version",1,
            "parameters",Map.of("spacing","regular"),"components",List.of(
                text("thread.category","caption","NEW MATCH","accent.mint"),
                text("thread.title","headline","You matched with "+page.peerName(),"text.primary"),
                text("thread.prompt","body","Ask when they’re free to play.","text.secondary"))));
        return result;
    }

    public String response(Object body) {
        var tree = json.valueToTree(body);
        if (!schema.validate(tree).isEmpty()) throw new SwipeFailure("storage_unavailable");
        var result = tree.path("result");
        if (result.has("header")) registry.validateNodes(result.get("header"),result.get("emptyState"));
        String value = tree.toString();
        if (value.getBytes(StandardCharsets.UTF_8).length > 524288) throw new SwipeFailure("storage_unavailable");
        return value;
    }
}
