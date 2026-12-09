package com.scout.backend.presentation.composition;

import java.util.List;
import org.springframework.stereotype.Component;
import static com.scout.backend.presentation.composition.Components.*;
import static com.scout.backend.presentation.composition.CompositionContext.*;

/** Presentation only: native verified PKCE correlation, not a screen GET, authorizes recovery. */
@Component
public final class PasswordRecoveryComposer {
    public enum ScreenName { FORGOT_PASSWORD, RESET_REQUESTED, NEW_PASSWORD, PASSWORD_UPDATED, RECOVERY_EXPIRED }
    public Document compose(ScreenName screen, CompositionContext context, String requestId) {
        if (!context.capabilities().contains(Capability.AUTH_RECOVERY_V1))
            throw new IllegalArgumentException("Unsupported client capability");
        var back = new Button("Back to sign in", new NavigateAction(Destination.LOGIN));
        var spec = switch (screen) {
            case FORGOT_PASSWORD -> new Spec("forgotPassword", NativeState.PUBLIC, "Let’s get you\nback in.",
                "Enter your email and we’ll send a password reset link.",
                new Form("auth.form", new FormParameters(FormMode.PASSWORD_RESET, null), List.of(
                    new Field("auth.email", new FieldParameters(FieldName.EMAIL, "Email address", "you@example.com", "We’ll send a secure link here.")))),
                new Button("Send reset link", new NativeAction(Operation.SEND_PASSWORD_RESET)), back);
            case RESET_REQUESTED -> new Spec("resetRequested", NativeState.RESET_REQUESTED, "Check your\ninbox.",
                "Your next step is in your email.",
                new Notice("auth.reset.notice", new NoticeParameters("Reset link requested",
                    "If an account exists for this email, you’ll receive a password reset link shortly. Check spam, too. For your security, we don’t confirm whether an email has an account.", Tone.INFO)),
                back, new Button("Request another reset link", new NativeAction(Operation.SEND_PASSWORD_RESET)));
            case NEW_PASSWORD -> new Spec("newPassword", NativeState.PASSWORD_RECOVERY, "Fresh password.\nSame player.",
                "Choose a new password to secure your account.",
                new Form("auth.form", new FormParameters(FormMode.UPDATE_PASSWORD, null), List.of(
                    new Field("auth.password", new FieldParameters(FieldName.PASSWORD, "New password", "••••••••••••", "Choose a long, unique password.")),
                    new Field("auth.passwordConfirmation", new FieldParameters(FieldName.PASSWORD_CONFIRMATION, "Confirm password", "••••••••••••", "Enter the same new password.")))),
                new Button("Save new password", new NativeAction(Operation.UPDATE_PASSWORD)), back);
            case PASSWORD_UPDATED -> new Spec("passwordUpdated", NativeState.PASSWORD_UPDATED, "You’re ready\nto get back in.",
                "Your new password is saved.",
                new Notice("auth.updated.notice", new NoticeParameters("Password updated", "Sign in with your new password to continue where you left off.", Tone.SUCCESS)),
                new Button("Sign in", new NavigateAction(Destination.LOGIN)), null);
            case RECOVERY_EXPIRED -> new Spec("recoveryExpired", NativeState.RECOVERY_EXPIRED, "That link has\nleft the court.",
                "This password reset link is invalid or has expired.",
                new Notice("auth.expired.notice", new NoticeParameters("Request a fresh link", "Use the newest email we send.", Tone.INFO)),
                new Button("Request a new reset link", new NavigateAction(Destination.FORGOT_PASSWORD)), back);
        };
        var document = new Document(1, requestId, new Template("auth_recovery", 1), List.of(
            new Screen("auth." + spec.id(), new ScreenParameters(spec.id(), spec.gate(), AuthMessages.forContext(context)), List.of(
                new Navigation("auth.navigation", new NavigationParameters("SCOUT", false)),
                new Introduction("auth.introduction", new IntroductionParameters("YOUR NEXT GOOD GAME", spec.title(), spec.detail())),
                new Stack("auth.body", new StackParameters(Spacing.REGULAR), List.of(spec.body())),
                new Actions("auth.actions", new ActionsParameters(spec.primary(), spec.secondary(), Placement.FOOTER))))));
        return new ComponentPresentationComposer().apply(document);
    }
    private record Spec(String id, NativeState gate, String title, String detail, Components.Component body, Button primary, Button secondary) {}
}
