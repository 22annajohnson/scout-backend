package com.scout.backend.presentation.swipe;

import com.scout.backend.domain.swipe.SwipeFailure;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import static org.assertj.core.api.Assertions.*;

class ExpansionTests {
    @Test void consentAndBoundsAreExplicit() {
        var request = new MockHttpServletRequest();
        assertThat(SwipeController.expansion(request)).isZero();
        request.addHeader("X-Scout-Expansion-Miles", "40");
        assertThatThrownBy(() -> SwipeController.expansion(request)).isInstanceOf(SwipeFailure.class);
        request.addHeader("X-Scout-Expand", "true");
        assertThat(SwipeController.expansion(request)).isEqualTo(40);
        request.addHeader("X-Scout-Expansion-Miles", "62");
        assertThatThrownBy(() -> SwipeController.expansion(request)).isInstanceOf(SwipeFailure.class);
        request.removeHeader("X-Scout-Expansion-Miles");
        assertThat(SwipeController.expansion(request)).isEqualTo(62);
        for (String limit : new String[]{"0", "-5", "63", "20.5", "99999999999"}) {
            request.addHeader("X-Scout-Expansion-Miles", limit);
            assertThatThrownBy(() -> SwipeController.expansion(request)).isInstanceOf(SwipeFailure.class);
            request.removeHeader("X-Scout-Expansion-Miles");
        }
    }
}
