package com.scout.backend.presentation;

import com.scout.backend.presentation.composition.AuthLoginComposer;
import com.scout.backend.presentation.composition.CompositionContext;
import com.scout.backend.presentation.composition.CompositionContext.Capability;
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
    private final AuthLoginComposer composer;
    public AuthScreenController(ScreenContract contract, AuthLoginComposer composer) {
        this.contract = contract;
        this.composer = composer;
        for (Capability capability : Capability.values()) compose(capability, "startup-validation");
    }
    @GetMapping(value = "/v1/screens/auth/login", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<?> login(@RequestHeader(value = "X-Scout-Capabilities", required = false) String capabilities) {
        String requestId = UUID.randomUUID().toString();
        Capability capability = "auth-composition-v2".equals(capabilities) ? Capability.AUTH_COMPOSITION_V2
                : "auth-composition-v1".equals(capabilities) ? Capability.AUTH_COMPOSITION_V1
                : "auth-v1".equals(capabilities) ? Capability.AUTH_V1 : null;
        if (capability == null) {
            return ResponseEntity.status(426).header("Cache-Control", "no-store")
                .body(Map.of("version", 1, "requestId", requestId, "error", Map.of(
                    "code", "client_upgrade_required", "message", "Update Scout to display this screen.", "retryable", false)));
        }
        return ResponseEntity.ok().header("Cache-Control", "no-store").body(compose(capability, requestId));
    }
    private String compose(Capability capability, String requestId) {
        // This route is public: never infer identity, entitlements or onboarding state from request inputs.
        // A future private context adapter must use the verified-account/domain boundary first.
        var context = CompositionContext.publicLogin(capability);
        var response = contract.serialize(composer.compose(context, requestId));
        if (capability == Capability.AUTH_V1) contract.validate(response);
        else if (capability == Capability.AUTH_COMPOSITION_V1) contract.validateComposition(response);
        else contract.validatePresentation(response);
        return response.toString();
    }
}
