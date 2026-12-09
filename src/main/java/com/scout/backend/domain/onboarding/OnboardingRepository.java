package com.scout.backend.domain.onboarding;
import java.util.UUID;
public interface OnboardingRepository {
    OnboardingState read(UUID verifiedUserId);
    Photo upload(UUID verifiedUserId, UUID idempotencyKey, long expectedRevision, byte[] jpeg);
    Photo photo(UUID verifiedUserId, UUID photoId);
    record Photo(UUID id, long revision, byte[] jpeg) {}
    OnboardingState submit(UUID verifiedUserId, OnboardingCommand command);
}
