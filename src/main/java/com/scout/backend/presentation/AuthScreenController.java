package com.scout.backend.presentation;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

@RestController
public final class AuthScreenController {
    private final ScreenContract contract;
    private final ObjectNode login;
    public AuthScreenController(ScreenContract contract) throws IOException {
        this.contract = contract;
        login = (ObjectNode) contract.read("/screens/auth-login.json");
        contract.validate(login); // Fail startup if a deployed composition is invalid.
    }
    @GetMapping(value = "/v1/screens/auth/login", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<?> login(@RequestHeader(value = "X-Scout-Capabilities", required = false) String capabilities) {
        String requestId = UUID.randomUUID().toString();
        if (!"auth-v1".equals(capabilities)) {
            return ResponseEntity.status(426).header("Cache-Control", "no-store")
                .body(Map.of("version", 1, "requestId", requestId, "error", Map.of(
                    "code", "client_upgrade_required", "message", "Update Scout to display this screen.", "retryable", false)));
        }
        ObjectNode response = login.deepCopy();
        response.put("requestId", requestId);
        contract.validate(response);
        return ResponseEntity.ok().header("Cache-Control", "no-store").body(response.toString());
    }
}
