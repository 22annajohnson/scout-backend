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
    private final com.scout.backend.presentation.registry.PresentationRegistry registry=com.scout.backend.presentation.registry.PresentationRegistry.shared();
    private final JsonSchema compositionSchema;
    private final JsonSchema presentationSchema;
    private final JsonSchema authFlowSchema;
    private final JsonSchema authMessagesSchema;
    private final JsonSchema recoverySchema;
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
        try (var input = getClass().getResourceAsStream("/contracts/auth-flow-v1/screen.schema.json")) {
            if (input == null) throw new IllegalStateException("Missing auth-flow schema");
            authFlowSchema = JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V202012).getSchema(input);
        }
        try (var input = getClass().getResourceAsStream("/contracts/auth-flow-v2/screen.schema.json")) {
            if (input == null) throw new IllegalStateException("Missing auth-message schema");
            authMessagesSchema = JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V202012).getSchema(input);
        }
        try (var input = getClass().getResourceAsStream("/contracts/auth-recovery-v1/screen.schema.json")) {
            if (input == null) throw new IllegalStateException("Missing recovery schema");
            recoverySchema = JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V202012).getSchema(input);
        }
    }
    public JsonNode serialize(com.scout.backend.presentation.composition.Components.Document document) {
        return mapper.valueToTree(document);
    }
    public void validateComposition(JsonNode screen) { validateComposition(screen, compositionSchema); }
    public void validatePresentation(JsonNode screen) { validateComposition(screen, presentationSchema); }
    public void validateAuthFlow(JsonNode screen) { validateAuthFlow(screen, authFlowSchema); }
    public void validateAuthMessages(JsonNode screen) { validateAuthFlow(screen, authMessagesSchema); }
    public void validateRecovery(JsonNode screen) { validateRecovery(screen,false); }
    public void validateRecovery(JsonNode screen,boolean shared) {
        if (!shared) {
            validateAuthFlow(screen, recoverySchema);
            return;
        }
        validateBounds(screen);
        registry.validate("auth-recovery-v1", screen);
        validateCompositionRules(screen);
        validateAuthRules(screen, true);
    }
    private void validateAuthFlow(JsonNode screen, JsonSchema selectedSchema) {
        validateComposition(screen, selectedSchema);
        validateAuthRules(screen, selectedSchema == recoverySchema);
    }
    private void validateAuthRules(JsonNode screen, boolean recovery) {
        JsonNode root = screen.path("components").get(0);
        String gate = root.path("parameters").path("requiredNativeState").asText();
        JsonNode form = find(root, "AuthForm");
        String mode = form == null ? "" : form.path("parameters").path("mode").asText();
        if (count(root, "AuthLegal") > 1) throw new IllegalArgumentException("Duplicate legal component");
        if (mode.equals("signUp") && (!gate.equals("public") || count(root, "AuthLegal") != 1))
            throw new IllegalArgumentException("Invalid signup composition");
        if (hasOperation(root, "auth.signUp") && (!mode.equals("signUp") || !gate.equals("public")))
            throw new IllegalArgumentException("Invalid signup action");
        if (hasOperation(root, "auth.signIn") && (!mode.equals("signIn") || !gate.equals("public")))
            throw new IllegalArgumentException("Invalid sign-in action");
        if (hasOperation(root, "auth.resendConfirmation") && (!gate.equals("confirmationPending") || form != null))
            throw new IllegalArgumentException("Invalid confirmation action");
        if (form != null && !(recovery && mode.equals("updatePassword") ? gate.equals("passwordRecovery") : gate.equals("public")))
            throw new IllegalArgumentException("Invalid credential form state");
        if (recovery && hasOperation(root, "auth.updatePassword") && (!mode.equals("updatePassword") || !gate.equals("passwordRecovery")))
            throw new IllegalArgumentException("Invalid password update action");
        if (recovery && hasOperation(root, "auth.sendPasswordReset")
                && !((mode.equals("passwordReset") && gate.equals("public")) || (form == null && gate.equals("resetRequested"))))
            throw new IllegalArgumentException("Invalid password reset action");
    }
    private JsonNode find(JsonNode node, String item) {
        if (node.path("item").asText().equals(item)) return node;
        for (JsonNode child : node.path("components")) { var found = find(child, item); if (found != null) return found; }
        return null;
    }
    private boolean hasOperation(JsonNode node, String operation) {
        if (node.isObject() && node.path("operation").asText().equals(operation)) return true;
        for (JsonNode child : node) if (hasOperation(child, operation)) return true;
        return false;
    }
    private void validateComposition(JsonNode screen, JsonSchema selectedSchema) {
        validateBounds(screen);
        if (!selectedSchema.validate(screen).isEmpty())
            throw new IllegalArgumentException("Invalid screen contract");
        validateCompositionRules(screen);
    }
    private void validateCompositionRules(JsonNode screen) {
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
