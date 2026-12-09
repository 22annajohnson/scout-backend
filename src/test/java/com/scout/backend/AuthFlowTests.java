package com.scout.backend;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.scout.backend.presentation.ScreenContract;
import com.scout.backend.presentation.composition.*;
import java.util.List;
import java.util.function.Consumer;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.EnumSource;
import static org.assertj.core.api.Assertions.*;
import static com.scout.backend.presentation.composition.CompositionContext.*;

class AuthFlowTests {
    private final ScreenContract contract = new ScreenContract();
    private final AuthFlowComposer composer = new AuthFlowComposer();
    AuthFlowTests() throws Exception {}
    private ObjectNode screen(AuthFlowComposer.ScreenName name) {
        return (ObjectNode) contract.serialize(composer.compose(name, CompositionContext.publicLogin(Capability.AUTH_FLOW_V1), "fixture-auth-flow-v1"));
    }
    @Test void signupMatchesOneSharedExample() throws Exception {
        var signup = screen(AuthFlowComposer.ScreenName.CREATE_ACCOUNT);
        contract.validateAuthFlow(signup);
        assertThat(signup).isEqualTo(Fixtures.read("/contracts/auth-flow-v1/fixtures/create-account.json"));
        assertThat(signup.findValuesAsText("operation")).containsExactly("auth.signUp");
        assertThat(signup.findValuesAsText("field")).containsExactly("email", "password", "passwordConfirmation");
        assertThat(signup.toString()).doesNotContain("https://", "accessToken", "refreshToken", "value");
    }
    @Test void confirmationIsNativeGatedAndNeverClaimsIdentity() throws Exception {
        var pending = screen(AuthFlowComposer.ScreenName.VERIFY_EMAIL);
        contract.validateAuthFlow(pending);
        assertThat(pending.at("/components/0/parameters/requiredNativeState").asText()).isEqualTo("confirmationPending");
        assertThat(pending.findValuesAsText("operation")).containsExactly("auth.resendConfirmation");
        assertThat(pending.findValuesAsText("item")).doesNotContain("AuthForm", "AuthField");
        assertThat(pending.toString()).doesNotContain("userId", "emailVerified", "accessToken");
        assertThatThrownBy(() -> contract.validateAuthFlow(Fixtures.read("/contracts/auth-flow-v1/fixtures/invalid/confirmation-gate-bypass.json")))
                .hasMessage("Invalid confirmation action");
    }
    @Test void fieldsAndLegalContentCanReorderWithinSupportedContainers() {
        var signup = screen(AuthFlowComposer.ScreenName.CREATE_ACCOUNT);
        var form = (ArrayNode) signup.at("/components/0/components/2/components/0/components");
        var first = form.remove(0); form.add(first);
        var body = (ArrayNode) signup.at("/components/0/components/2/components");
        var legal = body.remove(1); body.insert(0, legal);
        contract.validateAuthFlow(signup);
        assertThat(signup.findValuesAsText("field")).containsExactly("password", "passwordConfirmation", "email");
    }
    @ParameterizedTest @EnumSource(value=Capability.class, names={"AUTH_V1","AUTH_COMPOSITION_V1","AUTH_COMPOSITION_V2"})
    void oldCapabilitiesCannotReceiveNewFlow(Capability capability) {
        assertThatThrownBy(() -> composer.compose(AuthFlowComposer.ScreenName.CREATE_ACCOUNT, CompositionContext.publicLogin(capability), "test"))
                .hasMessage("Unsupported client capability");
    }
    static Arguments invalid(String name, String message, Consumer<ObjectNode> edit) { return Arguments.of(name, message, edit); }
    static Stream<Arguments> invalidSignup() {
        return Stream.of(
            invalid("credential-value", "Invalid screen contract", t -> ((ObjectNode)t.at("/components/0/components/2/components/0/components/0/parameters")).put("value", "forbidden")),
            invalid("duplicate-binding", "Invalid screen contract", t -> ((ObjectNode)t.at("/components/0/components/2/components/0/components/2/parameters")).put("field", "password")),
            invalid("missing-confirmation", "Invalid screen contract", t -> ((ArrayNode)t.at("/components/0/components/2/components/0/components")).remove(2)),
            invalid("legal-url", "Invalid screen contract", t -> ((ObjectNode)t.at("/components/0/components/2/components/1/parameters")).put("termsURL", "https://untrusted.invalid")),
            invalid("missing-legal", "Invalid signup composition", t -> ((ArrayNode)t.at("/components/0/components/2/components")).remove(1)),
            invalid("wrong-gate", "Invalid signup composition", t -> ((ObjectNode)t.at("/components/0/parameters")).put("requiredNativeState", "sessionVerified")),
            invalid("wrong-mode", "Invalid screen contract", t -> ((ObjectNode)t.at("/components/0/components/2/components/0/parameters")).put("mode", "signIn")),
            invalid("wrong-operation", "Invalid sign-in action", t -> ((ObjectNode)t.at("/components/0/components/3/parameters/primary/action")).put("operation", "auth.signIn")),
            invalid("unsupported-recovery", "Invalid screen contract", t -> ((ObjectNode)t.at("/components/0/components/3/parameters/primary/action")).put("operation", "auth.updatePassword")),
            invalid("success-navigation", "Invalid screen contract", t -> ((ObjectNode)t.at("/components/0/components/3/parameters/secondary/action")).put("destination", "auth.emailVerified"))
        );
    }
    @ParameterizedTest(name="{0}") @MethodSource("invalidSignup")
    void rejectsSpecificBoundary(String name, String message, Consumer<ObjectNode> edit) throws Exception {
        ObjectNode valid = (ObjectNode) Fixtures.read("/contracts/auth-flow-v1/fixtures/create-account.json");
        contract.validateAuthFlow(valid);
        ObjectNode invalid = valid.deepCopy(); edit.accept(invalid);
        assertThatThrownBy(() -> contract.validateAuthFlow(invalid)).as(name).hasMessage(message);
    }
    @Test void verifiedScreenCannotContainCredentialsEvenWithoutSubmitAction() {
        var login = (ObjectNode) contract.serialize(new AuthLoginComposer().compose(CompositionContext.publicLogin(Capability.AUTH_FLOW_V1), "test"));
        contract.validateAuthFlow(login);
        ((ObjectNode) login.at("/components/0/parameters")).put("requiredNativeState", "sessionVerified");
        ((ArrayNode) login.at("/components/0/components")).remove(3);
        assertThatThrownBy(() -> contract.validateAuthFlow(login)).hasMessage("Invalid credential form state");
    }
    @Test void newLoginRetainsNativeSignInButDoesNotOfferRecovery() {
        var login = contract.serialize(new AuthLoginComposer().compose(CompositionContext.publicLogin(Capability.AUTH_FLOW_V1), "test"));
        contract.validateAuthFlow(login);
        assertThat(login.findValuesAsText("destination")).containsExactly("auth.createAccount");
        assertThat(login.findValuesAsText("operation")).containsExactly("auth.signIn");
    }
}
