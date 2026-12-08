package com.scout.backend.presentation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.networknt.schema.JsonSchema;
import com.networknt.schema.JsonSchemaFactory;
import com.networknt.schema.SpecVersion;
import java.io.IOException;
import java.util.HashSet;
import java.util.Set;
import org.springframework.stereotype.Component;

/** Validates presentation only; never authorizes domain operations. */
@Component
public final class ScreenContract {
    private final ObjectMapper mapper = new ObjectMapper();
    private final JsonSchema schema;
    private final JsonSchema compositionSchema;
    private final JsonSchema presentationSchema;
    public ScreenContract() throws IOException {
        try (var input = getClass().getResourceAsStream("/contracts/v1/screen.schema.json")) {
            if (input == null) throw new IllegalStateException("Missing screen schema");
            schema = JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V202012).getSchema(input);
        }
        try (var input = getClass().getResourceAsStream("/contracts/composition-v1/screen.schema.json")) {
            if (input == null) throw new IllegalStateException("Missing composition schema");
            compositionSchema = JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V202012).getSchema(input);
        }
        try (var input = getClass().getResourceAsStream("/contracts/composition-v2/screen.schema.json")) {
            if (input == null) throw new IllegalStateException("Missing presentation schema");
            presentationSchema = JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V202012).getSchema(input);
        }
    }
    public JsonNode serialize(com.scout.backend.presentation.composition.Components.Document document) {
        return mapper.valueToTree(document);
    }
    public void validateComposition(JsonNode screen) { validateComposition(screen, compositionSchema); }
    public void validatePresentation(JsonNode screen) { validateComposition(screen, presentationSchema); }
    private void validateComposition(JsonNode screen, JsonSchema selectedSchema) {
        validateBounds(screen);
        if (!selectedSchema.validate(screen).isEmpty())
            throw new IllegalArgumentException("Invalid screen contract");
        JsonNode root = screen.path("components").get(0);
        validateProgress(root);
        if (count(root, "AuthForm") > 1 || count(root, "AuthNavigation") > 1)
            throw new IllegalArgumentException("Duplicate singleton component");
        long footers = java.util.stream.StreamSupport.stream(root.path("components").spliterator(), false)
                .filter(n -> n.path("item").asText().equals("AuthActions")
                        && n.path("parameters").path("placement").asText().equals("footer")).count();
        if (footers > 1 || (hasSignInAction(root) && count(root, "AuthForm") != 1))
            throw new IllegalArgumentException("Invalid action composition");
    }
    private void validateProgress(JsonNode node) {
        if (node.path("item").asText().equals("AuthProgress")
                && node.path("parameters").path("current").asInt() > node.path("parameters").path("total").asInt())
            throw new IllegalArgumentException("Invalid progress range");
        for (JsonNode child : node.path("components")) validateProgress(child);
    }
    private int count(JsonNode node, String item) {
        int result = node.path("item").asText().equals(item) ? 1 : 0;
        for (JsonNode child : node.path("components")) result += count(child, item);
        return result;
    }
    private boolean hasSignInAction(JsonNode node) {
        if (node.isObject() && node.path("operation").asText().equals("auth.signIn")) return true;
        for (JsonNode child : node) if (hasSignInAction(child)) return true;
        return false;
    }
    public void validate(JsonNode screen) {
        validateBounds(screen);
        if (!schema.validate(screen).isEmpty()) {
            // Never put instance values or schema diagnostics in logs/errors.
            throw new IllegalArgumentException("Invalid screen contract");
        }
    }
    private void validateBounds(JsonNode screen) {
        if (screen.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 65536)
            throw new IllegalArgumentException("Invalid screen contract");
        Set<String> ids = new HashSet<>();
        for (JsonNode node : screen.path("components")) visit(node, ids, 1);
    }
    private void visit(JsonNode node, Set<String> ids, int depth) {
        if (depth > 6 || !ids.add(node.path("id").asText()) || ids.size() > 100)
            throw new IllegalArgumentException("Invalid component tree");
        for (JsonNode child : node.path("components")) visit(child, ids, depth + 1);
    }
}
