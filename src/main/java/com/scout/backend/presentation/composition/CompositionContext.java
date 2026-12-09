package com.scout.backend.presentation.composition;

import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** Server-owned snapshot. Capabilities influence presentation, never authorization. Never serialized. */
public record CompositionContext(Optional<VerifiedIdentity> identity, Set<Entitlement> entitlements,
                                 OnboardingState onboarding, Set<Capability> capabilities) {
    public CompositionContext {
        identity = java.util.Objects.requireNonNull(identity);
        entitlements = Set.copyOf(entitlements);
        capabilities = Set.copyOf(capabilities);
        java.util.Objects.requireNonNull(onboarding);
        if (identity.isEmpty() && onboarding != OnboardingState.UNKNOWN)
            throw new IllegalArgumentException("Private state requires verified identity");
    }
    /** Construct only after the server's account-verification boundary, not from a request subject. */
    public record VerifiedIdentity(UUID userId) {
        public VerifiedIdentity { java.util.Objects.requireNonNull(userId); }
    }
    public enum Entitlement { CREATE_ACCOUNT, RESUME_ONBOARDING }
    public enum OnboardingState { UNKNOWN, NOT_STARTED, IN_PROGRESS, COMPLETE }
    public enum Capability { AUTH_V1, AUTH_COMPOSITION_V1, AUTH_COMPOSITION_V2, AUTH_FLOW_V1, AUTH_FLOW_V2, AUTH_RECOVERY_V1 }
    public static CompositionContext publicLogin(Capability capability) {
        return new CompositionContext(Optional.empty(), Set.of(Entitlement.CREATE_ACCOUNT),
                OnboardingState.UNKNOWN, Set.of(capability));
    }
}
