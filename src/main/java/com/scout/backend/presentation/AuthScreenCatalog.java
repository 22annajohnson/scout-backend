package com.scout.backend.presentation;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Component;

/** Public composition is never evidence of a successful native authentication operation. */
@Component
public final class AuthScreenCatalog {
    public static final Set<String> SCREENS = Set.of("login", "createAccount", "verifyEmail", "emailVerified",
        "forgotPassword", "resetEmailSent", "newPassword", "passwordUpdated", "invalidCredentials",
        "expiredResetLink", "confirmationResend", "connectionIssue", "signingIn", "passwordMismatch",
        "confirmationExpired", "sessionExpired", "requestConfirmation");
    private final ScreenContract contract;
    private final ObjectNode login;
    private final Map<String, ObjectNode> screens = new LinkedHashMap<>();
    public AuthScreenCatalog(ScreenContract contract) throws IOException {
        this.contract = contract;
        login = (ObjectNode) contract.read("/screens/auth-login.json");
        contract.validate(login);
        for (String name : SCREENS) {
            var screen = (ObjectNode) contract.read("/screens/v2/auth-" + name + ".json");
            contract.validateAuthV2(screen);
            screens.put(name, screen);
        }
    }
    public ObjectNode compose(String screenId, boolean expanded) {
        var template = expanded ? screens.get(screenId) : "login".equals(screenId) ? login : null;
        if (template == null) return null;
        var result = template.deepCopy();
        result.put("requestId", UUID.randomUUID().toString());
        if (expanded) contract.validateAuthV2(result); else contract.validate(result);
        return result;
    }
}
