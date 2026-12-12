package com.scout.backend.presentation.profile;
import com.scout.backend.domain.profile.*;
import com.scout.backend.domain.account.VerifiedAccountService;
import java.util.Map;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
class ProfileControllerTests {
    @Test void incompletePublicationIsValidationNotAuthenticationFailure()throws Exception {
        var controller=new ProfileController(mock(ProfileRepository.class),mock(VerifiedAccountService.class));
        var response=controller.failure(new ProfileFailure("profile_required",Map.of("bio","Add a short introduction.")));
        assertThat(response.getStatusCode().value()).isEqualTo(422);
        assertThat(response.getBody()).contains("profile_required","fieldErrors","Add a short introduction.");
        assertThat(controller.failure(new ProfileFailure("onboarding_required")).getStatusCode().value()).isEqualTo(409);
        assertThat(controller.failure(new ProfileFailure("forbidden")).getStatusCode().value()).isEqualTo(403);
    }
}
