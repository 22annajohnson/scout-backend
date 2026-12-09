package com.scout.backend.domain.onboarding;
import java.util.UUID;
public record OnboardingCommand(UUID idempotencyKey,long expectedRevision,Action action,
        String firstName,Integer age,String sportId,Double latitude,Double longitude,UUID photoId) {
    public enum Action { start,saveBasics,saveLocation,skipLocation,saveSport,savePhoto,skipPhoto,back }
}
