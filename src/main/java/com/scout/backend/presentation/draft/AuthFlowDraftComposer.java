package com.scout.backend.presentation.draft;

import com.scout.backend.presentation.composition.AuthLoginComposer;
import com.scout.backend.presentation.composition.ComponentPresentationComposer;
import com.scout.backend.presentation.composition.CompositionContext;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import static com.scout.backend.presentation.composition.Components.*;

/** Design-only composition. Deliberately not a Spring bean, route, or supported wire capability. */
public final class AuthFlowDraftComposer {
    public static final String PROPOSED_CAPABILITY = "auth-flow-v1";
    public enum Flow {
        LOGIN, CREATE_ACCOUNT, REQUEST_CONFIRMATION, VERIFY_EMAIL, CONFIRMATION_RESEND,
        CONFIRMATION_EXPIRED, EMAIL_VERIFIED, FORGOT_PASSWORD, RESET_EMAIL_SENT,
        NEW_PASSWORD, PASSWORD_MISMATCH, PASSWORD_UPDATED, EXPIRED_RESET_LINK,
        SIGNING_IN, INVALID_CREDENTIALS, CONNECTION_ISSUE, SESSION_EXPIRED
    }
    /** Requirements for future native work; these are NOT assertions of actual client state. */
    public enum NativeResult {
        NONE, CONFIRMATION_PENDING, EMAIL_CONFIRMED, RESET_EMAIL_SENT, RECOVERY_SESSION,
        PASSWORD_UPDATED, SIGN_IN_PENDING, INVALID_CREDENTIALS, NETWORK_FAILURE, SESSION_EXPIRED, EXPIRED_LINK
    }
    public enum NativeOperation { SIGN_IN, SIGN_UP, RESEND_CONFIRMATION, SEND_PASSWORD_RESET, UPDATE_PASSWORD, CONTINUE_SESSION, RETRY }
    public enum LocalField { EMAIL, PASSWORD, PASSWORD_CONFIRMATION }
    public record Requirements(NativeResult requiredResult, NativeOperation operation, List<LocalField> fields,
                               boolean legalConfigurationRequired, boolean providerVerificationRequired) {
        public Requirements { fields = List.copyOf(fields); }
    }
    public record Draft(Flow flow, Requirements requirements, Document preview) {}

    public Requirements requirements(Flow flow) {
        return switch (Objects.requireNonNull(flow)) {
            case LOGIN -> requirement(NativeResult.NONE, NativeOperation.SIGN_IN, false, false, LocalField.EMAIL, LocalField.PASSWORD);
            case CREATE_ACCOUNT -> requirement(NativeResult.NONE, NativeOperation.SIGN_UP, true, true, LocalField.EMAIL, LocalField.PASSWORD, LocalField.PASSWORD_CONFIRMATION);
            case REQUEST_CONFIRMATION -> requirement(NativeResult.NONE, NativeOperation.RESEND_CONFIRMATION, false, true, LocalField.EMAIL);
            case VERIFY_EMAIL, CONFIRMATION_RESEND -> requirement(NativeResult.CONFIRMATION_PENDING, NativeOperation.RESEND_CONFIRMATION, false, true);
            case CONFIRMATION_EXPIRED -> requirement(NativeResult.EXPIRED_LINK, NativeOperation.RESEND_CONFIRMATION, false, true, LocalField.EMAIL);
            case EMAIL_VERIFIED -> requirement(NativeResult.EMAIL_CONFIRMED, NativeOperation.CONTINUE_SESSION, false, true);
            case FORGOT_PASSWORD -> requirement(NativeResult.NONE, NativeOperation.SEND_PASSWORD_RESET, false, true, LocalField.EMAIL);
            case RESET_EMAIL_SENT -> requirement(NativeResult.RESET_EMAIL_SENT, NativeOperation.SEND_PASSWORD_RESET, false, true, LocalField.EMAIL);
            case NEW_PASSWORD, PASSWORD_MISMATCH -> requirement(NativeResult.RECOVERY_SESSION, NativeOperation.UPDATE_PASSWORD, false, true, LocalField.PASSWORD, LocalField.PASSWORD_CONFIRMATION);
            case PASSWORD_UPDATED -> requirement(NativeResult.PASSWORD_UPDATED, NativeOperation.CONTINUE_SESSION, false, true);
            case EXPIRED_RESET_LINK -> requirement(NativeResult.EXPIRED_LINK, NativeOperation.SEND_PASSWORD_RESET, false, true, LocalField.EMAIL);
            case SIGNING_IN -> requirement(NativeResult.SIGN_IN_PENDING, null, false, false);
            case INVALID_CREDENTIALS -> requirement(NativeResult.INVALID_CREDENTIALS, NativeOperation.SIGN_IN, false, false, LocalField.EMAIL, LocalField.PASSWORD);
            case CONNECTION_ISSUE -> requirement(NativeResult.NETWORK_FAILURE, NativeOperation.RETRY, false, false);
            case SESSION_EXPIRED -> requirement(NativeResult.SESSION_EXPIRED, NativeOperation.SIGN_IN, false, false, LocalField.EMAIL, LocalField.PASSWORD);
        };
    }
    private Requirements requirement(NativeResult result, NativeOperation operation, boolean legal, boolean provider, LocalField... fields) {
        return new Requirements(result, operation, List.of(fields), legal, provider);
    }

    /** Only login is executable. Other previews explain missing integrations using existing typed components. */
    public Draft compose(Flow flow, CompositionContext context, boolean legalConfigured, String requestId) {
        var requirements = requirements(flow);
        if (flow == Flow.LOGIN) return new Draft(flow, requirements, new AuthLoginComposer().compose(context, requestId));
        if (!context.capabilities().contains(CompositionContext.Capability.AUTH_COMPOSITION_V2))
            throw new IllegalArgumentException("Draft preview requires styled composition support");
        var body = new ArrayList<Component>();
        body.add(new Notice("auth.draft.native", new NoticeParameters("Not available yet",
                "This flow needs a reviewed native implementation before it can be enabled.", Tone.INFO)));
        if (requirements.legalConfigurationRequired() && !legalConfigured)
            body.add(new Notice("auth.draft.legal", new NoticeParameters("Legal configuration missing",
                    "Approved Terms and Privacy links are required before signup.", Tone.INFO)));
        if (requirements.providerVerificationRequired())
            body.add(new Notice("auth.draft.provider", new NoticeParameters("Provider verification pending",
                    "Email delivery, callback state and failure handling still require integration tests.", Tone.INFO)));
        var preview = new Document(1, requestId, new Template("auth_flow_draft", 1), List.of(
                new Screen("auth.draft", new ScreenParameters("auth.draft", NativeState.PUBLIC), List.of(
                    new Navigation("auth.navigation", new NavigationParameters("SCOUT", false)),
                    new Introduction("auth.introduction", new IntroductionParameters("AUTHENTICATION DRAFT", title(flow),
                            "Preview only. No credentials or account operation are submitted.")),
                    new Stack("auth.draft.body", new StackParameters(Spacing.REGULAR), body)))));
        return new Draft(flow, requirements, new ComponentPresentationComposer().apply(preview));
    }
    private String title(Flow flow) {
        return switch (flow) {
            case CREATE_ACCOUNT -> "Create account";
            case REQUEST_CONFIRMATION, VERIFY_EMAIL, CONFIRMATION_RESEND -> "Confirm your email";
            case CONFIRMATION_EXPIRED -> "Confirmation link expired";
            case EMAIL_VERIFIED -> "Email confirmation result";
            case FORGOT_PASSWORD, RESET_EMAIL_SENT -> "Password reset";
            case NEW_PASSWORD, PASSWORD_MISMATCH -> "Choose a new password";
            case PASSWORD_UPDATED -> "Password update result";
            case EXPIRED_RESET_LINK -> "Reset link expired";
            case SIGNING_IN -> "Signing in";
            case INVALID_CREDENTIALS -> "Sign-in error";
            case CONNECTION_ISSUE -> "Connection issue";
            case SESSION_EXPIRED -> "Session expired";
            case LOGIN -> "Sign in";
        };
    }
}
