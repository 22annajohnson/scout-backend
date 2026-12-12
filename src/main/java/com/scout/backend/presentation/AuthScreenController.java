package com.scout.backend.presentation;

import com.scout.backend.presentation.composition.AuthLoginComposer;
import com.scout.backend.presentation.composition.AuthFlowComposer;
import com.scout.backend.presentation.composition.PasswordRecoveryComposer;
import org.springframework.web.bind.annotation.PathVariable;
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
    private final AuthFlowComposer flows;
    private final PasswordRecoveryComposer recovery;
    public AuthScreenController(ScreenContract contract, AuthLoginComposer composer, AuthFlowComposer flows, PasswordRecoveryComposer recovery) {
        this.contract = contract;
        this.composer = composer;
        this.flows = flows;
        this.recovery = recovery;
        for (Capability capability : Capability.values()) compose("login", capability, "startup-validation");
        compose("createAccount", Capability.AUTH_FLOW_V1, "startup-validation");
        compose("verifyEmail", Capability.AUTH_FLOW_V1, "startup-validation");
        compose("createAccount", Capability.AUTH_FLOW_V2, "startup-validation");
        compose("verifyEmail", Capability.AUTH_FLOW_V2, "startup-validation");
        for (String screen : new String[]{"createAccount", "verifyEmail", "forgotPassword", "resetRequested", "newPassword", "passwordUpdated", "recoveryExpired"})
            compose(screen, Capability.AUTH_RECOVERY_V1, "startup-validation");
    }
    @GetMapping(value = "/v1/screens/auth/{screenId}", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<?> screen(@PathVariable String screenId, @RequestHeader(value = "X-Scout-Capabilities", required = false) String capabilities, @RequestHeader(value="X-Scout-Components",required=false) String components) {
        String requestId = UUID.randomUUID().toString();
        Capability capability = "auth-recovery-v1".equals(capabilities) ? Capability.AUTH_RECOVERY_V1 : "auth-flow-v2".equals(capabilities) ? Capability.AUTH_FLOW_V2 : "auth-flow-v1".equals(capabilities) ? Capability.AUTH_FLOW_V1 : "auth-composition-v2".equals(capabilities) ? Capability.AUTH_COMPOSITION_V2
                : "auth-composition-v1".equals(capabilities) ? Capability.AUTH_COMPOSITION_V1
                : "auth-v1".equals(capabilities) ? Capability.AUTH_V1 : null;
        boolean signupRoute = screenId.equals("createAccount") || screenId.equals("verifyEmail");
        if (capability == null || (!screenId.equals("login") && capability != Capability.AUTH_RECOVERY_V1
                && !(signupRoute && (capability == Capability.AUTH_FLOW_V1 || capability == Capability.AUTH_FLOW_V2)))) {
            return ResponseEntity.status(426).header("Cache-Control", "no-store")
                .body(Map.of("version", 1, "requestId", requestId, "error", Map.of(
                    "code", "client_upgrade_required", "message", "Update Scout to display this screen.", "retryable", false)));
        }
        return ResponseEntity.ok().header("Cache-Control", "no-store").body(compose(screenId, capability, requestId, components != null));
    }
    private String compose(String screenId, Capability capability, String requestId) { return compose(screenId,capability,requestId,false); }
    private String compose(String screenId, Capability capability, String requestId,boolean shared) {
        // This route is public: never infer identity, entitlements or onboarding state from request inputs.
        // A future private context adapter must use the verified-account/domain boundary first.
        var context = CompositionContext.publicLogin(capability);
        var document = switch (screenId) {
            case "login" -> composer.compose(context, requestId);
            case "createAccount" -> flows.compose(AuthFlowComposer.ScreenName.CREATE_ACCOUNT, context, requestId);
            case "verifyEmail" -> flows.compose(AuthFlowComposer.ScreenName.VERIFY_EMAIL, context, requestId);
            case "forgotPassword" -> recovery.compose(PasswordRecoveryComposer.ScreenName.FORGOT_PASSWORD, context, requestId);
            case "resetRequested" -> recovery.compose(PasswordRecoveryComposer.ScreenName.RESET_REQUESTED, context, requestId);
            case "newPassword" -> recovery.compose(PasswordRecoveryComposer.ScreenName.NEW_PASSWORD, context, requestId);
            case "passwordUpdated" -> recovery.compose(PasswordRecoveryComposer.ScreenName.PASSWORD_UPDATED, context, requestId);
            case "recoveryExpired" -> recovery.compose(PasswordRecoveryComposer.ScreenName.RECOVERY_EXPIRED, context, requestId);
            default -> throw new IllegalArgumentException("Unsupported auth screen");
        };
        var response = contract.serialize(document);
        if (capability == Capability.AUTH_RECOVERY_V1) contract.validateRecovery(response,shared);
        else if (capability == Capability.AUTH_FLOW_V2) contract.validateAuthMessages(response);
        else if (capability == Capability.AUTH_FLOW_V1) contract.validateAuthFlow(response);
        else if (capability == Capability.AUTH_V1) contract.validate(response);
        else if (capability == Capability.AUTH_COMPOSITION_V1) contract.validateComposition(response);
        else contract.validatePresentation(response);
        return response.toString();
    }
}
