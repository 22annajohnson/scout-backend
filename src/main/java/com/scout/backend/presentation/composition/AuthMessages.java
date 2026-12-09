package com.scout.backend.presentation.composition;

/** Display copy only. Native SDK outcomes select the key; messages never grant authority. */
@com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
public record AuthMessages(
        String missingCredentials,
        String legalUnavailable,
        String passwordMismatch,
        String signupUnavailable,
        String confirmationRequired,
        String confirmationResent,
        String resendFailed,
        String invalidCallback,
        String signOutFailed,
        String unavailableFlow,
        String invalidCredentials,
        String weakPassword,
        String rateLimited,
        String sessionExpired,
        String verificationFailed,
        String missingEmail, String missingPassword, String resetRequestFailed, String passwordUpdateFailed, String recoveryExpired) {
    public static AuthMessages forContext(CompositionContext context) {
        boolean recovery = context.capabilities().contains(CompositionContext.Capability.AUTH_RECOVERY_V1);
        return recovery || context.capabilities().contains(CompositionContext.Capability.AUTH_FLOW_V2) ? new AuthMessages(
            "Enter your email address and password.",
            "Account creation is waiting for Scout’s legal information.",
            "Your passwords don’t match.",
            "Account creation is unavailable. Please try again later.",
            "Confirm your email before signing in.",
            "If confirmation is available, check your inbox for a new link.",
            "We couldn’t request another email. Wait a moment and try again.",
            "This link is invalid or expired. Please request another link.",
            "Sign-out could not finish. Please try again before closing Scout.",
            "This account flow is not available yet.",
            "We couldn’t sign you in. Check your email and password.",
            recovery ? "Choose a strong password that is different from your current password." : "Choose a stronger, unique password and try again.",
            "Too many requests. Please wait before trying again.",
            "Your session could not be verified. Please sign in again.",
            "We couldn’t verify your session. Check your connection and try again.",
            recovery ? "Enter your email address." : null,
            recovery ? "Enter and confirm your new password." : null,
            recovery ? "We couldn’t request a reset link. Please try again." : null,
            recovery ? "We couldn’t update your password. Please try again." : null,
            recovery ? "This password reset link is invalid or has expired. Request a new link." : null) : null;
    }
}
