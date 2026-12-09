package com.scout.backend.presentation.composition;

import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Component;
import static com.scout.backend.presentation.composition.Components.*;
import static com.scout.backend.presentation.composition.CompositionContext.*;

@Component
public final class AuthLoginComposer {
    public Document compose(CompositionContext context, String requestId) {
        boolean recovery = context.capabilities().contains(Capability.AUTH_RECOVERY_V1);
        boolean flow = recovery || context.capabilities().contains(Capability.AUTH_FLOW_V1) || context.capabilities().contains(Capability.AUTH_FLOW_V2);
        boolean styled = flow || context.capabilities().contains(Capability.AUTH_COMPOSITION_V2);
        boolean modern = styled || context.capabilities().contains(Capability.AUTH_COMPOSITION_V1);
        if (!modern && !context.capabilities().contains(Capability.AUTH_V1))
            throw new IllegalArgumentException("Unsupported client capability");
        // Legacy clients receive the original public login composition, never private variants.
        boolean verified = modern && context.identity().isPresent();
        var children = new ArrayList<Components.Component>();
        children.add(new Navigation("auth.navigation", new NavigationParameters("SCOUT", false)));
        children.add(new Introduction("auth.introduction", new IntroductionParameters("YOUR NEXT GOOD GAME",
                verified ? "Welcome back." : "Good to have\nyou back.",
                verified ? "Your Scout session is verified." : "Sign in to Scout.")));
        if (verified) {
            if (context.onboarding() == OnboardingState.IN_PROGRESS
                    && context.entitlements().contains(Entitlement.RESUME_ONBOARDING)) {
                children.add(new Notice("auth.onboarding.resume", new NoticeParameters("Your setup is saved",
                        "You can continue from where you left off.", Tone.INFO)));
            } else if (context.onboarding() == OnboardingState.COMPLETE) {
                children.add(new Notice("auth.onboarding.complete", new NoticeParameters("You’re ready",
                        "Your Scout setup is complete.", Tone.SUCCESS)));
            }
        } else {
            Form form = signInForm(modern, flow && !recovery);
            children.add(modern ? new Stack("auth.credentials", new StackParameters(Spacing.REGULAR), List.of(form)) : form);
            Button signup = (!modern || context.entitlements().contains(Entitlement.CREATE_ACCOUNT))
                    ? new Button("New here? Create an account", new NavigateAction(Destination.CREATE_ACCOUNT)) : null;
            children.add(new Actions("auth.actions", new ActionsParameters(
                    new Button("Sign in", new NativeAction(Operation.SIGN_IN)), signup, modern ? Placement.FOOTER : null)));
        }
        Document result = new Document(1, requestId, new Template(modern ? "auth_entry" : "auth_login", 1), List.of(
                new Screen("auth.login", new ScreenParameters("login", modern
                        ? (verified ? NativeState.SESSION_VERIFIED : NativeState.PUBLIC) : null, AuthMessages.forContext(context)), children)));
        return styled ? new ComponentPresentationComposer().apply(result) : result;
    }
    private Form signInForm(boolean modern, boolean flow) {
        return new Form("auth.form", new FormParameters(FormMode.SIGN_IN,
                flow ? null : new Button("Forgot password?", new NavigateAction(Destination.FORGOT_PASSWORD))), List.of(
            new Field("auth.email", new FieldParameters(FieldName.EMAIL, "Email address", "you@example.com",
                    modern ? "" : "The email you signed up with.")),
            new Field("auth.password", new FieldParameters(FieldName.PASSWORD, "Password", "••••••••••••",
                    modern ? "" : "Your password stays private."))));
    }
}
