package com.scout.backend;

import com.scout.backend.presentation.ScreenContract;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class ScreenContractTests {
    @Test void validatesEveryExpandedCompositionAndRejectsGateBypasses() throws Exception {
        var contract = new ScreenContract();
        var catalog = new com.scout.backend.presentation.AuthScreenCatalog(contract);
        for (String name : com.scout.backend.presentation.AuthScreenCatalog.SCREENS) {
            var golden = contract.read("/contracts/v2/fixtures/auth-" + name + ".json");
            var actual = catalog.compose(name, true);
            actual.put("requestId", golden.path("requestId").asText());
            assertThat(actual).as(name).isEqualTo(golden);
            contract.validateAuthV2(golden);
        }
        for (String name : new String[] {"recovery-gate-bypass", "success-navigation-bypass", "credential-value"}) {
            var fixture = contract.read("/contracts/v2/fixtures/invalid/" + name + ".json");
            assertThatThrownBy(() -> contract.validateAuthV2(fixture)).as(name).isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test void validatesCanonicalScreenAndRejectsUnsafeFixtures() throws Exception {
        var contract = new ScreenContract();
        contract.validate(contract.read("/contracts/v1/fixtures/auth-login.json"));
        for (String name : new String[] {"unknown-component", "unknown-action", "duplicate-id", "credential-value", "unsafe-navigation"}) {
            var fixture = contract.read("/contracts/v1/fixtures/invalid/" + name + ".json");
            assertThatThrownBy(() -> contract.validate(fixture)).as(name).isInstanceOf(IllegalArgumentException.class);
        }
    }
}
