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
    private final JsonSchema authV2;
    public ScreenContract() throws IOException {
        try (var input = getClass().getResourceAsStream("/contracts/v1/screen.schema.json")) {
            if (input == null) throw new IllegalStateException("Missing screen schema");
            schema = JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V202012).getSchema(input);
        }
        try (var input = getClass().getResourceAsStream("/contracts/v2/screen.schema.json")) {
            if (input == null) throw new IllegalStateException("Missing v2 screen schema");
            authV2 = JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V202012).getSchema(input);
        }
    }
    public JsonNode read(String resource) throws IOException {
        try (var input = getClass().getResourceAsStream(resource)) {
            if (input == null) throw new IllegalStateException("Missing screen composition");
            return mapper.readTree(input);
        }
    }
    public void validate(JsonNode screen) { validate(screen, schema); }
    public void validateAuthV2(JsonNode screen) { validate(screen, authV2); }
    private void validate(JsonNode screen, JsonSchema selectedSchema) {
        if (screen.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 65536
                || !selectedSchema.validate(screen).isEmpty()) {
            // Never put instance values or schema diagnostics in logs/errors.
            throw new IllegalArgumentException("Invalid screen contract");
        }
        Set<String> ids = new HashSet<>();
        for (JsonNode node : screen.path("components")) visit(node, ids, 1);
    }
    private void visit(JsonNode node, Set<String> ids, int depth) {
        if (depth > 6 || !ids.add(node.path("id").asText()) || ids.size() > 100)
            throw new IllegalArgumentException("Invalid component tree");
        for (JsonNode child : node.path("components")) visit(child, ids, depth + 1);
    }
}
