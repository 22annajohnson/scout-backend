package com.scout.backend;

import com.scout.backend.presentation.ScreenContract;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class ScreenContractTests {
    @Test void validatesCanonicalScreenAndRejectsUnsafeFixtures() throws Exception {
        var contract = new ScreenContract();
        contract.validate(Fixtures.read("/contracts/v1/fixtures/auth-login.json"));
        for (String name : new String[] {"unknown-component", "unknown-action", "duplicate-id", "credential-value", "unsafe-navigation"}) {
            var fixture = Fixtures.read("/contracts/v1/fixtures/invalid/" + name + ".json");
            assertThatThrownBy(() -> contract.validate(fixture)).as(name).isInstanceOf(IllegalArgumentException.class);
        }
    }
}
