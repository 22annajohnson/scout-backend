package com.scout.backend;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.scout.backend.presentation.ScreenContract;
import com.scout.backend.presentation.composition.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import static org.assertj.core.api.Assertions.*;
import static com.scout.backend.presentation.composition.CompositionContext.*;

class PasswordRecoveryTests {
    private final ScreenContract contract = new ScreenContract();
    private final PasswordRecoveryComposer composer = new PasswordRecoveryComposer();
    PasswordRecoveryTests() throws Exception {}
    private ObjectNode screen(PasswordRecoveryComposer.ScreenName name) {
        return (ObjectNode)contract.serialize(composer.compose(name, CompositionContext.publicLogin(Capability.AUTH_RECOVERY_V1), "fixture-auth-recovery-v1"));
    }
    @ParameterizedTest @EnumSource(PasswordRecoveryComposer.ScreenName.class)
    void allRecoveryStatesAreTypedAndIndependentlyGated(PasswordRecoveryComposer.ScreenName name) {
        var tree = screen(name); contract.validateRecovery(tree);
        contract.validateRecovery(tree, true);
        var expected = switch(name) {
            case FORGOT_PASSWORD -> "public";
            case RESET_REQUESTED -> "resetRequested";
            case NEW_PASSWORD -> "passwordRecovery";
            case PASSWORD_UPDATED -> "passwordUpdated";
            case RECOVERY_EXPIRED -> "recoveryExpired";
        };
        assertThat(tree.at("/components/0/parameters/requiredNativeState").asText()).isEqualTo(expected);
        assertThat(tree.at("/components/0/parameters/messages").size()).isEqualTo(20);
        assertThat(tree.toString()).doesNotContain("accessToken", "refreshToken", "userId", "codeVerifier");
        if (name == PasswordRecoveryComposer.ScreenName.PASSWORD_UPDATED)
            assertThat(tree.findValuesAsText("operation")).isEmpty();
    }
    @Test void oneGoldenAndIndependentGateBypassAnchorSharedAgreement() throws Exception {
        assertThat(screen(PasswordRecoveryComposer.ScreenName.NEW_PASSWORD))
            .isEqualTo(Fixtures.read("/contracts/auth-recovery-v1/fixtures/new-password.json"));
        assertThatThrownBy(() -> contract.validateRecovery(Fixtures.read("/contracts/auth-recovery-v1/fixtures/invalid/public-password-update.json")))
            .hasMessage("Invalid credential form state");
    }
    @ParameterizedTest @ValueSource(strings={"public", "sessionVerified", "resetRequested", "passwordUpdated", "recoveryExpired"})
    void passwordFormCannotUseAnotherState(String state) {
        var tree=screen(PasswordRecoveryComposer.ScreenName.NEW_PASSWORD);contract.validateRecovery(tree);
        ((ObjectNode)tree.at("/components/0/parameters")).put("requiredNativeState",state);
        assertThatThrownBy(() -> contract.validateRecovery(tree)).hasMessage("Invalid credential form state");
    }
    @Test void sharedRecoveryRetainsShapeSizeAndCredentialChecks() {
        var tree = screen(PasswordRecoveryComposer.ScreenName.NEW_PASSWORD);
        tree.put("unexpected", true);
        assertThatThrownBy(() -> contract.validateRecovery(tree, true)).hasMessage("Invalid shared presentation");
        tree.remove("unexpected");
        ((ObjectNode)tree.at("/components/0/parameters")).put("requiredNativeState", "public");
        assertThatThrownBy(() -> contract.validateRecovery(tree, true)).hasMessage("Invalid credential form state");
        tree.put("requestId", "x".repeat(65536));
        assertThatThrownBy(() -> contract.validateRecovery(tree, true)).hasMessage("Invalid screen contract");
    }
    @Test void nativeOperationsMustMatchFormAndGate() {
        var request=screen(PasswordRecoveryComposer.ScreenName.FORGOT_PASSWORD);contract.validateRecovery(request);
        ((ObjectNode)request.at("/components/0/components/3/parameters/primary/action")).put("operation","auth.updatePassword");
        assertThatThrownBy(() -> contract.validateRecovery(request)).hasMessage("Invalid password update action");
        assertThatThrownBy(() -> contract.validateRecovery(request, true)).hasMessage("Invalid password update action");
        var resend=screen(PasswordRecoveryComposer.ScreenName.RESET_REQUESTED);contract.validateRecovery(resend);
        ((ObjectNode)resend.at("/components/0/parameters")).put("requiredNativeState","public");
        assertThatThrownBy(() -> contract.validateRecovery(resend)).hasMessage("Invalid password reset action");
    }
    @Test void updateFieldsCanReorderButNotAcceptEmailOrCredentialValues() {
        var tree=screen(PasswordRecoveryComposer.ScreenName.NEW_PASSWORD);
        var fields=(ArrayNode)tree.at("/components/0/components/2/components/0/components");
        fields.add(fields.remove(0));contract.validateRecovery(tree);
        var parameters=(ObjectNode)fields.get(0).path("parameters");parameters.put("value","forbidden");
        assertThatThrownBy(() -> contract.validateRecovery(tree)).hasMessage("Invalid screen contract");
        parameters.remove("value");parameters.put("field","email");
        assertThatThrownBy(() -> contract.validateRecovery(tree)).hasMessage("Invalid screen contract");
    }
    @Test void oldCapabilitiesRejectRecoveryAndOldCatalogBytesStayExact() throws Exception {
        for (var cap:Capability.values()) if(cap != Capability.AUTH_RECOVERY_V1)
            assertThatThrownBy(() -> composer.compose(PasswordRecoveryComposer.ScreenName.NEW_PASSWORD,CompositionContext.publicLogin(cap),"test"))
                .hasMessage("Unsupported client capability");
        var old=new AuthFlowComposer().compose(AuthFlowComposer.ScreenName.CREATE_ACCOUNT,
            CompositionContext.publicLogin(Capability.AUTH_FLOW_V2),"fixture-auth-flow-v2");
        assertThat(contract.serialize(old)).isEqualTo(Fixtures.read("/contracts/auth-flow-v2/fixtures/create-account.json"));
        assertThatThrownBy(() -> contract.validateAuthMessages(screen(PasswordRecoveryComposer.ScreenName.NEW_PASSWORD))).hasMessage("Invalid screen contract");
    }
}
