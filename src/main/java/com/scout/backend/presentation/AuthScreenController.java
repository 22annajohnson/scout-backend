package com.scout.backend.presentation;

import java.util.Map;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

@RestController
public final class AuthScreenController {
    private final AuthScreenCatalog catalog;
    public AuthScreenController(AuthScreenCatalog catalog) { this.catalog = catalog; }
    @GetMapping(value = "/v1/screens/auth/{screenId}", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<?> screen(@PathVariable String screenId,
            @RequestHeader(value = "X-Scout-Capabilities", required = false) String capabilities) {
        boolean expanded = "auth-v2".equals(capabilities);
        if (!expanded && !("auth-v1".equals(capabilities) && "login".equals(screenId)))
            return error(426, "client_upgrade_required", "Update Scout to display this screen.");
        var response = catalog.compose(screenId, expanded);
        if (response == null) return error(404, "not_found", "Screen unavailable.");
        return ResponseEntity.ok().header("Cache-Control", "no-store").body(response.toString());
    }
    private ResponseEntity<?> error(int status, String code, String message) {
        return ResponseEntity.status(status).header("Cache-Control", "no-store")
            .body(Map.of("version", 1, "requestId", UUID.randomUUID().toString(),
                "error", Map.of("code", code, "message", message, "retryable", false)));
    }
}
