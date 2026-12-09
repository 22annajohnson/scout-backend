package com.scout.backend.presentation.composition;

import java.util.List;
import org.springframework.stereotype.Component;
import static com.scout.backend.presentation.composition.Components.*;
import static com.scout.backend.presentation.composition.CompositionContext.*;

/** Public presentation only. Credentials, pending email and confirmation proof never enter the BFF. */
@Component
public final class AuthFlowComposer {
    public enum ScreenName { CREATE_ACCOUNT, VERIFY_EMAIL }
    public Document compose(ScreenName name, CompositionContext context, String requestId) {
        if (!context.capabilities().contains(Capability.AUTH_RECOVERY_V1) && !context.capabilities().contains(Capability.AUTH_FLOW_V1) && !context.capabilities().contains(Capability.AUTH_FLOW_V2))
            throw new IllegalArgumentException("Unsupported client capability");
        boolean signup = name == ScreenName.CREATE_ACCOUNT;
        List<Components.Component> body = signup ? List.of(
            new Form("auth.form", new FormParameters(FormMode.SIGN_UP, null), List.of(
                new Field("auth.email", new FieldParameters(FieldName.EMAIL, "Email address", "you@example.com", "")),
                new Field("auth.password", new FieldParameters(FieldName.PASSWORD, "Password", "Create a password", "")),
                new Field("auth.passwordConfirmation", new FieldParameters(FieldName.PASSWORD_CONFIRMATION, "Confirm password", "Re-enter your password", "")))),
            new Legal("auth.legal", new LegalParameters("By creating an account, you agree to our Terms and acknowledge our Privacy Policy.", "Terms", "Privacy Policy")))
            : List.of(new Notice("auth.confirmation", new NoticeParameters("Check your email",
                    "If confirmation is needed, a link will arrive at the address you entered. Open it to continue.", Tone.INFO)));
        String screenId = signup ? "createAccount" : "verifyEmail";
        var document = new Document(1, requestId, new Template("auth_flow", 1), List.of(
            new Screen("auth." + screenId, new ScreenParameters(screenId,
                    signup ? NativeState.PUBLIC : NativeState.CONFIRMATION_PENDING, AuthMessages.forContext(context)), List.of(
                new Navigation("auth.navigation", new NavigationParameters("SCOUT", false)),
                new Introduction("auth.introduction", new IntroductionParameters("YOUR NEXT GOOD GAME",
                    signup ? "Your next game\nstarts here." : "One quick check.\nThen you’re in.",
                    signup ? "Create your Scout account to get started." : "Check your inbox to confirm your email address.")),
                new Stack("auth.body", new StackParameters(Spacing.REGULAR), body),
                new Actions("auth.actions", new ActionsParameters(
                    signup ? new Button("Create account", new NativeAction(Operation.SIGN_UP))
                        : new Button("Back to sign in", new NavigateAction(Destination.LOGIN)),
                    signup ? new Button("Back to sign in", new NavigateAction(Destination.LOGIN))
                        : new Button("Resend confirmation email", new NativeAction(Operation.RESEND_CONFIRMATION)), Placement.FOOTER))))));
        return new ComponentPresentationComposer().apply(document);
    }
}
