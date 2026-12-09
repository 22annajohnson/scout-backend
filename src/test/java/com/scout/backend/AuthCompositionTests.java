package com.scout.backend;

import com.fasterxml.jackson.databind.JsonNode;
import com.scout.backend.presentation.ScreenContract;
import com.scout.backend.presentation.composition.AuthLoginComposer;
import com.scout.backend.presentation.composition.CompositionContext;
import java.util.List;
import java.util.Set;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.Arguments;
import static org.assertj.core.api.Assertions.*;
import static com.scout.backend.presentation.composition.Components.*;
import static com.scout.backend.presentation.composition.CompositionContext.*;

class AuthCompositionTests {
    private final ScreenContract contract = new ScreenContract();
    private final AuthLoginComposer composer = new AuthLoginComposer();
    AuthCompositionTests() throws Exception {}
    private static final UUID USER = UUID.fromString("00000000-0000-4000-8000-000000000001");

    static Stream<Arguments> states() {
        var cases = new java.util.ArrayList<Arguments>();
        for (Capability capability : List.of(Capability.AUTH_COMPOSITION_V1, Capability.AUTH_COMPOSITION_V2, Capability.AUTH_FLOW_V1, Capability.AUTH_FLOW_V2, Capability.AUTH_RECOVERY_V1)) {
            for (Set<Entitlement> permissions : List.of(Set.<Entitlement>of(), Set.of(Entitlement.CREATE_ACCOUNT),
                    Set.of(Entitlement.RESUME_ONBOARDING), Set.of(Entitlement.CREATE_ACCOUNT, Entitlement.RESUME_ONBOARDING))) {
                cases.add(Arguments.of(new CompositionContext(Optional.empty(), permissions, OnboardingState.UNKNOWN, Set.of(capability)),
                        true, permissions.contains(Entitlement.CREATE_ACCOUNT), ""));
                for (OnboardingState state : OnboardingState.values()) {
                    // Business policy expectations, asserted structurally rather than by full serialized snapshots.
                    String notice = switch (state) {
                        case COMPLETE -> "auth.onboarding.complete";
                        case IN_PROGRESS -> permissions.contains(Entitlement.RESUME_ONBOARDING) ? "auth.onboarding.resume" : "";
                        default -> "";
                    };
                    cases.add(Arguments.of(new CompositionContext(Optional.of(new VerifiedIdentity(USER)), permissions, state, Set.of(capability)),
                            false, false, notice));
                }
            }
        }
        return cases.stream();
    }
    @ParameterizedTest @MethodSource("states")
    void accountAndEntitlementStateMatrixNeedsNoJsonSnapshot(CompositionContext context, boolean form, boolean signup, String notice) {
        JsonNode actual = contract.serialize(composer.compose(context, "state-test"));
        if (context.capabilities().contains(Capability.AUTH_RECOVERY_V1)) contract.validateRecovery(actual);
        else if (context.capabilities().contains(Capability.AUTH_FLOW_V2)) contract.validateAuthMessages(actual);
        else if (context.capabilities().contains(Capability.AUTH_FLOW_V1)) contract.validateAuthFlow(actual);
        else if (context.capabilities().contains(Capability.AUTH_COMPOSITION_V2)) contract.validatePresentation(actual);
        else contract.validateComposition(actual);
        assertThat(actual.findValuesAsText("item").contains("AuthForm")).isEqualTo(form);
        assertThat(actual.findValuesAsText("operation").contains("auth.signIn")).isEqualTo(form);
        assertThat(actual.findValuesAsText("destination").contains("auth.createAccount")).isEqualTo(signup);
        var notices = actual.findValuesAsText("id").stream().filter(id -> id.startsWith("auth.onboarding.")).toList();
        assertThat(notices).containsExactlyElementsOf(notice.isEmpty() ? List.of() : List.of(notice));
        assertThat(actual.at("/components/0/parameters/requiredNativeState").asText()).isEqualTo(form ? "public" : "sessionVerified");
        assertThat(actual.toString()).doesNotContain(USER.toString(), "userId", "entitlements", "accessToken");
    }
    @Test void rejectsPrivateStateWithoutVerifiedAccount() {
        for (var state : List.of(OnboardingState.NOT_STARTED, OnboardingState.IN_PROGRESS, OnboardingState.COMPLETE))
            assertThatThrownBy(() -> new CompositionContext(Optional.empty(), Set.of(), state, Set.of(Capability.AUTH_COMPOSITION_V1)))
                .isInstanceOf(IllegalArgumentException.class).hasMessage("Private state requires verified identity");
    }
    @Test void reusableTypedLayoutMatchesOneIndependentSharedExample() throws Exception {
        var login = composer.compose(CompositionContext.publicLogin(Capability.AUTH_COMPOSITION_V1), "fixture-composition-v1");
        Screen root = (Screen) login.components().get(0);
        Form form = (Form)((Stack)root.components().get(2)).components().get(0);
        Form reordered = new Form(form.id(), new FormParameters(FormMode.SIGN_IN, null), List.of(
                form.components().get(1), new Notice("auth.form.notice", new NoticeParameters("Welcome", "Sign in securely on your device.", Tone.INFO)), form.components().get(0)));
        Actions actions = (Actions)root.components().get(3);
        Actions inline = new Actions(actions.id(), new ActionsParameters(actions.parameters().primary(), null, Placement.INLINE));
        var alternate = new Document(1, "fixture-composition-v1", new Template("auth_alternate", 7), List.of(
            new Screen(root.id(), root.parameters(), List.of(root.components().get(1), root.components().get(0),
                new Stack("auth.outer", new StackParameters(Spacing.COMPACT), List.of(
                    new Stack("auth.inner", new StackParameters(Spacing.REGULAR), List.of(reordered)), inline))))));
        JsonNode actual = contract.serialize(alternate);
        contract.validateComposition(actual);
        assertThat(actual).isEqualTo(Fixtures.read("/contracts/composition-v1/fixtures/alternate-layout.json"));
    }
    @Test void oldCapabilityKeepsExactPublicLoginRegardlessOfPrivateState() throws Exception {
        var context = new CompositionContext(Optional.of(new VerifiedIdentity(USER)), Set.of(), OnboardingState.COMPLETE, Set.of(Capability.AUTH_V1));
        var actual = contract.serialize(composer.compose(context, "fixture-auth-login-v1"));
        contract.validate(actual);
        assertThat(actual).isEqualTo(Fixtures.read("/contracts/v1/fixtures/auth-login.json"));
        assertThatThrownBy(() -> composer.compose(new CompositionContext(Optional.empty(), Set.of(), OnboardingState.UNKNOWN, Set.of()), "test"))
            .isInstanceOf(IllegalArgumentException.class).hasMessage("Unsupported client capability");
    }
}
