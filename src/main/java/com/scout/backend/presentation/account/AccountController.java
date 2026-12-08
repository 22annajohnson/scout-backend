package com.scout.backend.presentation.account;

import com.scout.backend.domain.account.AccountAccessException;
import com.scout.backend.domain.account.VerifiedAccountService;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public final class AccountController {
    private final VerifiedAccountService accounts;
    public AccountController(VerifiedAccountService accounts) { this.accounts = accounts; }
    @GetMapping("/v1/me")
    public ResponseEntity<?> me(@AuthenticationPrincipal Jwt jwt) {
        var userId = accounts.requireVerifiedAccount(UUID.fromString(jwt.getSubject()), jwt.getTokenValue());
        return ResponseEntity.ok().header("Cache-Control", "no-store").body(Map.of(
            "version", 1, "requestId", UUID.randomUUID().toString(), "result", Map.of(
                "userId", userId.toString(), "emailVerified", true)));
    }
    @ExceptionHandler(AccountAccessException.class)
    ResponseEntity<?> failed(AccountAccessException exception) {
        int status = switch (exception.reason()) {
            case UNAUTHENTICATED -> 401;
            case FORBIDDEN -> 403;
            case PROVIDER_UNAVAILABLE -> 503;
        };
        String code = exception.reason().name().toLowerCase(java.util.Locale.ROOT);
        return ResponseEntity.status(status).header("Cache-Control", "no-store").body(Map.of(
            "version", 1, "requestId", UUID.randomUUID().toString(), "error", Map.of(
                "code", code, "message", status == 503 ? "Account verification is temporarily unavailable." : "Account verification is required.",
                "retryable", status == 503)));
    }
}
