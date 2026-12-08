package com.scout.backend;

import com.scout.backend.presentation.ScreenContract;
import com.scout.backend.presentation.draft.AuthFlowDraftComposer;
import com.scout.backend.presentation.composition.CompositionContext;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.api.Test;
import static com.scout.backend.presentation.draft.AuthFlowDraftComposer.*;
import static org.assertj.core.api.Assertions.*;

class AuthFlowDraftTests {
    private final AuthFlowDraftComposer composer = new AuthFlowDraftComposer();
    @ParameterizedTest @EnumSource(Flow.class)
    void typedDraftsValidateWithoutPerStateSnapshots(Flow flow) throws Exception {
        var contract = new ScreenContract();
        for (boolean legalConfigured : new boolean[]{false, true}) {
            var draft = composer.compose(flow, CompositionContext.publicLogin(CompositionContext.Capability.AUTH_COMPOSITION_V2), legalConfigured, "draft-test");
            var tree = contract.serialize(draft.preview());
            contract.validatePresentation(tree);
            if (flow != Flow.LOGIN) {
                assertThat(tree.findValues("operation")).isEmpty();
                assertThat(tree.findValues("destination")).isEmpty();
                assertThat(tree.findValuesAsText("item")).doesNotContain("AuthForm", "AuthField", "AuthActions");
                assertThat(tree.findValuesAsText("id").contains("auth.draft.legal"))
                        .isEqualTo(flow == Flow.CREATE_ACCOUNT && !legalConfigured);
            }
            assertThat(tree.toString()).doesNotContain("accessToken", "refreshToken", "passwordConfirmation", "https://");
        }
    }
    @Test void futureSecurityRequirementsAreExplicitNotWireAuthorization() {
        assertThat(composer.requirements(Flow.CREATE_ACCOUNT).legalConfigurationRequired()).isTrue();
        for (Flow flow : new Flow[]{Flow.NEW_PASSWORD, Flow.PASSWORD_MISMATCH}) {
            assertThat(composer.requirements(flow).requiredResult()).isEqualTo(NativeResult.RECOVERY_SESSION);
            assertThat(composer.requirements(flow).operation()).isEqualTo(NativeOperation.UPDATE_PASSWORD);
        }
        assertThat(composer.requirements(Flow.EMAIL_VERIFIED).requiredResult()).isEqualTo(NativeResult.EMAIL_CONFIRMED);
        assertThat(composer.requirements(Flow.PASSWORD_UPDATED).requiredResult()).isEqualTo(NativeResult.PASSWORD_UPDATED);
        assertThat(composer.requirements(Flow.SIGNING_IN).operation()).isNull();
        assertThat(composer.requirements(Flow.CONNECTION_ISSUE).operation()).isEqualTo(NativeOperation.RETRY);
    }
    @ParameterizedTest @EnumSource(value=CompositionContext.Capability.class, names={"AUTH_V1","AUTH_COMPOSITION_V1"})
    void draftNeverExpandsOlderClients(CompositionContext.Capability capability) {
        assertThatThrownBy(() -> composer.compose(Flow.CREATE_ACCOUNT, CompositionContext.publicLogin(capability), false, "draft-test"))
                .hasMessage("Draft preview requires styled composition support");
    }
}
