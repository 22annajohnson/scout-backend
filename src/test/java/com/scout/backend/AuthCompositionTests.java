package com.scout.backend;

import com.fasterxml.jackson.databind.JsonNode;
import com.scout.backend.presentation.ScreenContract;
import com.scout.backend.presentation.composition.AuthLoginComposer;
import com.scout.backend.presentation.composition.CompositionContext;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.LinkedHashMap;
import java.util.Set;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;
import static com.scout.backend.presentation.composition.Components.*;
import static com.scout.backend.presentation.composition.CompositionContext.*;

class AuthCompositionTests {
    private final ScreenContract contract = new ScreenContract();
    private final AuthLoginComposer composer = new AuthLoginComposer();
    AuthCompositionTests() throws Exception {}

    private CompositionContext context(boolean verified, Set<Entitlement> entitlements, OnboardingState state) {
        return new CompositionContext(verified ? Optional.of(new VerifiedIdentity(UUID.fromString("00000000-0000-4000-8000-000000000001")))
                : Optional.empty(), entitlements, state, Set.of(Capability.AUTH_COMPOSITION_V1));
    }
    private Document document(CompositionContext context) { return composer.compose(context, "fixture-composition-v1"); }
    private Map<String, Document> examples() {
        Map<String, Document> examples = new LinkedHashMap<>();
        examples.put("anonymous", document(CompositionContext.publicLogin(Capability.AUTH_COMPOSITION_V1)));
        examples.put("signup-unavailable", document(context(false, Set.of(), OnboardingState.UNKNOWN)));
        examples.put("resume-onboarding", document(context(true, Set.of(Entitlement.RESUME_ONBOARDING), OnboardingState.IN_PROGRESS)));
        examples.put("resume-not-entitled", document(context(true, Set.of(), OnboardingState.IN_PROGRESS)));
        examples.put("onboarding-complete", document(context(true, Set.of(), OnboardingState.COMPLETE)));
        // A different valid composition assembled from the SAME typed vocabulary, not a new template shape.
        Screen root = (Screen) examples.get("anonymous").components().get(0);
        Form form = (Form)((Stack)root.components().get(2)).components().get(0);
        Form reordered = new Form(form.id(), new FormParameters(FormMode.SIGN_IN, null), List.of(
                form.components().get(1), new Notice("auth.form.notice", new NoticeParameters("Welcome", "Sign in securely on your device.", Tone.INFO)), form.components().get(0)));
        Actions actions = (Actions) root.components().get(3);
        Actions inline = new Actions(actions.id(), new ActionsParameters(actions.parameters().primary(), null, Placement.INLINE));
        examples.put("alternate-layout", new Document(1, "fixture-composition-v1", new Template("auth_alternate", 7), List.of(
            new Screen(root.id(), root.parameters(), List.of(root.components().get(1), root.components().get(0),
                new Stack("auth.outer", new StackParameters(Spacing.COMPACT), List.of(
                    new Stack("auth.inner", new StackParameters(Spacing.REGULAR), List.of(reordered)), inline)))))));
        return examples;
    }
    @Test void stateDependentTypedCompositionsMatchSharedGoldens() throws Exception {
        for (var example : examples().entrySet()) {
            JsonNode actual = contract.serialize(example.getValue());
            contract.validateComposition(actual);
            Path path = Path.of("contracts/composition-v1/fixtures/" + example.getKey() + ".json");
            if (Boolean.getBoolean("scout.updateGoldens")) Files.writeString(path, actual.toPrettyString() + "\n");
            if (Boolean.getBoolean("scout.updateGoldens")) continue;
            assertThat(actual).as(example.getKey()).isEqualTo(Fixtures.read("/contracts/composition-v1/fixtures/" + example.getKey() + ".json"));
            assertThat(actual.toString()).doesNotContain("00000000-0000", "userId", "entitlements", "accessToken");
        }
    }
    @Test void conditionsDependOnTrustedIdentityEntitlementAndState() {
        var examples = examples();
        String anonymous = contract.serialize(examples.get("anonymous")).toString();
        String unavailable = contract.serialize(examples.get("signup-unavailable")).toString();
        assertThat(anonymous).contains("auth.createAccount").doesNotContain("auth.onboarding.resume");
        assertThat(unavailable).doesNotContain("auth.createAccount");
        assertThat(contract.serialize(examples.get("resume-onboarding")).toString()).contains("auth.onboarding.resume", "sessionVerified").doesNotContain("AuthForm", "auth.signIn");
        assertThat(contract.serialize(examples.get("resume-not-entitled")).toString()).doesNotContain("AuthNotice");
        assertThat(contract.serialize(examples.get("onboarding-complete")).toString()).contains("auth.onboarding.complete").doesNotContain("auth.onboarding.resume");
        assertThatThrownBy(() -> context(false, Set.of(), OnboardingState.COMPLETE)).isInstanceOf(IllegalArgumentException.class);
    }
    @Test void oldCapabilityKeepsExactPublicLoginRegardlessOfPrivateState() throws Exception {
        var c = new CompositionContext(Optional.of(new VerifiedIdentity(UUID.randomUUID())), Set.of(), OnboardingState.COMPLETE, Set.of(Capability.AUTH_V1));
        var actual = contract.serialize(composer.compose(c, "fixture-auth-login-v1"));
        contract.validate(actual);
        assertThat(actual).isEqualTo(Fixtures.read("/contracts/v1/fixtures/auth-login.json"));
        assertThatThrownBy(() -> composer.compose(new CompositionContext(Optional.empty(), Set.of(), OnboardingState.UNKNOWN, Set.of()), "test"))
            .isInstanceOf(IllegalArgumentException.class);
    }
    @Test void unsafeAndUnsupportedCompositionsFailClosed() throws Exception {
        for (String name : new String[]{"unknown-component", "nested-footer", "duplicate-field", "duplicate-form", "credential-value", "unsafe-navigation", "missing-form", "duplicate-id", "duplicate-footer", "nested-navigation", "too-deep"}) {
            assertThatThrownBy(() -> contract.validateComposition(Fixtures.read("/contracts/composition-v1/fixtures/invalid/" + name + ".json")))
                .as(name).isInstanceOf(IllegalArgumentException.class);
        }
    }
}
