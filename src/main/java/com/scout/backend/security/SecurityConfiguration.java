package com.scout.backend.security;

import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;

@Configuration
public class SecurityConfiguration {
    @Bean
    JwtDecoder jwtDecoder(
            @Value("${spring.security.oauth2.resourceserver.jwt.issuer-uri}") String issuer,
            @Value("${spring.security.oauth2.resourceserver.jwt.jwk-set-uri}") String jwks) {
        var decoder = NimbusJwtDecoder.withJwkSetUri(jwks)
            .jwsAlgorithms(algorithms -> {
                algorithms.clear();
                algorithms.add(SignatureAlgorithm.ES256);
                algorithms.add(SignatureAlgorithm.RS256);
            }).build();
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
            JwtValidators.createDefaultWithIssuer(issuer), jwt -> {
                boolean validSubject;
                try {
                    validSubject = UUID.fromString(jwt.getSubject()).toString().equals(jwt.getSubject());
                } catch (IllegalArgumentException | NullPointerException exception) {
                    validSubject = false;
                }
                return validSubject && jwt.getExpiresAt() != null
                    && jwt.getAudience() != null && jwt.getAudience().contains("authenticated")
                    && "authenticated".equals(jwt.getClaimAsString("role"))
                    ? OAuth2TokenValidatorResult.success()
                    : OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token"));
            }));
        return decoder;
    }

    @Bean
    SecurityFilterChain apiSecurity(HttpSecurity http) throws Exception {
        return http
            // Native clients send bearer tokens; no cookies or server-side sessions.
            .csrf(csrf -> csrf.disable())
            .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(auth -> auth
                .requestMatchers(HttpMethod.GET, "/actuator/health", "/actuator/health/liveness",
                    "/actuator/health/readiness").permitAll()
                .requestMatchers(HttpMethod.GET, "/v1/screens/auth/login",
                    "/v1/screens/auth/createAccount", "/v1/screens/auth/verifyEmail", "/v1/screens/auth/forgotPassword", "/v1/screens/auth/resetRequested",
                    "/v1/screens/auth/newPassword", "/v1/screens/auth/passwordUpdated", "/v1/screens/auth/recoveryExpired").permitAll()
                .requestMatchers(HttpMethod.GET, "/v1/session", "/v1/me", "/v1/onboarding", "/v1/onboarding/photo/*", "/v1/swipe/candidates", "/v1/swipe/candidates/*/photos/*").authenticated()
                .requestMatchers(HttpMethod.POST, "/v1/onboarding/actions", "/v1/swipe/actions").authenticated()
                .requestMatchers(HttpMethod.GET, "/v1/matches", "/v1/matches/*", "/v1/matches/*/photos/*", "/v1/matches/*/messages", "/v1/matches/*/games").authenticated()
                .requestMatchers(HttpMethod.POST, "/v1/matches/*/ack", "/v1/matches/*/messages", "/v1/matches/*/messages/read", "/v1/matches/*/games", "/v1/matches/*/games/*/accept", "/v1/matches/*/games/*/decline",
                    "/v1/matches/*/games/*/reschedule", "/v1/matches/*/games/*/cancel").authenticated()
                .requestMatchers(HttpMethod.PUT, "/v1/onboarding/photo", "/v1/profile/photos").authenticated()
                .requestMatchers(HttpMethod.GET, "/v1/profile", "/v1/profile/photos/*").authenticated()
                .requestMatchers(HttpMethod.POST, "/v1/profile/actions", "/v1/profile/radius").authenticated()
                .anyRequest().denyAll())
            .oauth2ResourceServer(resource -> resource.jwt(Customizer.withDefaults()))
            .build();
    }
}
