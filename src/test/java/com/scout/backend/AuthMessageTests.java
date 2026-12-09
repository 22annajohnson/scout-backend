package com.scout.backend;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.scout.backend.presentation.ScreenContract;
import com.scout.backend.presentation.composition.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import static org.assertj.core.api.Assertions.*;
import static com.scout.backend.presentation.composition.CompositionContext.*;

class AuthMessageTests {
    private final ScreenContract contract = new ScreenContract();
    AuthMessageTests() throws Exception {}
    @Test void typedCatalogMatchesSingleGoldenAndPreservesV1Behavior() throws Exception {
        var composer = new AuthFlowComposer();
        for (var screen : AuthFlowComposer.ScreenName.values()) {
            var old = (ObjectNode) contract.serialize(composer.compose(screen, CompositionContext.publicLogin(Capability.AUTH_FLOW_V1), "fixture-auth-flow-v2"));
            var current = (ObjectNode) contract.serialize(composer.compose(screen, CompositionContext.publicLogin(Capability.AUTH_FLOW_V2), "fixture-auth-flow-v2"));
            contract.validateAuthMessages(current);
            if (screen == AuthFlowComposer.ScreenName.CREATE_ACCOUNT)
                assertThat(current).isEqualTo(Fixtures.read("/contracts/auth-flow-v2/fixtures/create-account.json"));
            assertThat(current.at("/components/0/parameters/messages").size()).isEqualTo(15);
            assertThatThrownBy(() -> contract.validateAuthFlow(current)).hasMessage("Invalid screen contract");
            ((ObjectNode)current.at("/components/0/parameters")).remove("messages");
            assertThat(current).isEqualTo(old);
            contract.validateAuthFlow(current);
        }
    }
    @ParameterizedTest @ValueSource(strings={"missing-catalog", "missing-key", "unknown-key", "empty", "oversize", "wrong-type"})
    void rejectsInvalidCatalog(String mutation) throws Exception {
        var tree = (ObjectNode) Fixtures.read("/contracts/auth-flow-v2/fixtures/create-account.json");
        contract.validateAuthMessages(tree);
        var messages = (ObjectNode) tree.at("/components/0/parameters/messages");
        switch (mutation) {
            case "missing-catalog" -> ((ObjectNode)tree.at("/components/0/parameters")).remove("messages");
            case "missing-key" -> messages.remove("verificationFailed");
            case "unknown-key" -> messages.put("authorizeSession", "Never authority");
            case "empty" -> messages.put("verificationFailed", "");
            case "oversize" -> messages.put("verificationFailed", "x".repeat(241));
            case "wrong-type" -> messages.put("verificationFailed", true);
            default -> throw new AssertionError(mutation);
        }
        assertThatThrownBy(() -> contract.validateAuthMessages(tree)).hasMessage("Invalid screen contract");
    }
    @Test void copyCanChangeWithoutChangingActionsOrNativeGate() throws Exception {
        var tree = (ObjectNode) Fixtures.read("/contracts/auth-flow-v2/fixtures/create-account.json");
        contract.validateAuthMessages(tree);
        var operations = tree.findValuesAsText("operation");
        var gate = tree.at("/components/0/parameters/requiredNativeState").deepCopy();
        ((ObjectNode)tree.at("/components/0/parameters/messages")).put("verificationFailed", "Try again later.");
        contract.validateAuthMessages(tree);
        assertThat(tree.findValuesAsText("operation")).isEqualTo(operations);
        assertThat(tree.at("/components/0/parameters/requiredNativeState")).isEqualTo(gate);
    }
}
