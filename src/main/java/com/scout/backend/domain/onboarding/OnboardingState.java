package com.scout.backend.domain.onboarding;
import java.util.UUID;
public record OnboardingState(UUID userId, long revision, int currentStep, int reachedStep,
        String firstName, Integer age, String sportId, boolean completed,
        String locationStatus, Double latitude, Double longitude, String photoStatus, UUID photoId) {
    public static OnboardingState fresh(UUID userId) { return new OnboardingState(userId,0,0,0,null,null,null,false,"unset",null,null,"unset",null); }
    public String stepName() { return new String[]{"welcome","basics","location","sport","photo","ready"}[currentStep]; }
}
