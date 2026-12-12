package com.scout.backend.presentation.swipe;

import com.scout.backend.domain.account.*;
import com.scout.backend.domain.swipe.*;
import java.io.IOException;
import java.util.*;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
public final class SwipeController {
    private final VerifiedAccountService accounts;
    private final SwipeRepository repository;
    private final SwipeContract contract;
    public SwipeController(VerifiedAccountService accounts, SwipeRepository repository, @org.springframework.beans.factory.annotation.Value("${scout.swipe.demo-preview:false}") boolean demoPreview) throws IOException {
        this.accounts = accounts; this.repository = repository; this.contract = new SwipeContract(demoPreview);
    }
    @GetMapping("/v1/swipe/candidates")
    ResponseEntity<String> candidates(@AuthenticationPrincipal Jwt jwt,
            @RequestHeader(value="X-Scout-Capabilities",required=false) String capability,@RequestHeader(value="X-Scout-Components",required=false)String components) {
        var actor = actor(jwt, capability);
        return ResponseEntity.ok().header("Cache-Control","no-store").contentType(MediaType.APPLICATION_JSON).body(contract.response(contract.deck(actor, repository.candidates(actor), UUID.randomUUID().toString()),components!=null));
    }
    @PostMapping(value="/v1/swipe/actions", consumes=MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<String> submit(@AuthenticationPrincipal Jwt jwt,
            @RequestHeader(value="X-Scout-Capabilities",required=false) String capability, @RequestBody String body) {
        var actor = actor(jwt, capability);
        return json(200, contract.envelope(UUID.randomUUID().toString(), repository.submit(actor, contract.command(body))));
    }
    @GetMapping("/v1/swipe/candidates/{candidateId}/photos/{photoId}")
    ResponseEntity<byte[]> photo(@AuthenticationPrincipal Jwt jwt,
            @RequestHeader(value="X-Scout-Capabilities",required=false) String capability,
            @PathVariable String candidateId, @PathVariable String photoId) {
        var actor = actor(jwt, capability);
        UUID candidate, photo;
        try { candidate = UUID.fromString(candidateId); photo = UUID.fromString(photoId); }
        catch (IllegalArgumentException failure) { throw new SwipeFailure("photo_not_found"); }
        return ResponseEntity.ok().header("Cache-Control", "no-store").header("X-Content-Type-Options", "nosniff")
            .contentType(MediaType.IMAGE_JPEG).body(repository.photo(actor, candidate, photo));
    }
    private UUID actor(Jwt jwt, String capability) {
        if (!"swipe-v1".equals(capability)) throw new SwipeFailure("unsupported_capability");
        return accounts.requireVerifiedAccount(UUID.fromString(jwt.getSubject()), jwt.getTokenValue());
    }
    @ExceptionHandler(SwipeFailure.class)
    ResponseEntity<String> failure(SwipeFailure failure) {
        int status = switch (failure.code()) {
            case "storage_unavailable" -> 503;
            case "unsupported_capability" -> 426;
            case "onboarding_required" -> 403;
            case "candidate_unavailable", "photo_not_found" -> 404;
            case "idempotency_conflict", "already_actioned", "profile_required" -> 409;
            default -> 422;
        };
        String message = switch (failure.code()) {
            case "storage_unavailable" -> "Players are temporarily unavailable. Please try again.";
            case "unsupported_capability" -> "Update Scout to browse players.";
            case "onboarding_required" -> "Complete your starter setup before browsing players.";
            case "profile_required" -> "Complete and publish your profile before passing or liking players.";
            case "candidate_unavailable", "photo_not_found" -> "This profile or photo is no longer available.";
            case "idempotency_conflict" -> "This request changed. Refresh before trying again.";
            case "already_actioned" -> "You have already saved a different choice for this player.";
            default -> "This choice could not be accepted.";
        };
        return error(status, failure.code(), message);
    }
    @ExceptionHandler(AccountAccessException.class)
    ResponseEntity<String> accountFailure(AccountAccessException failure) {
        int status = switch (failure.reason()) { case UNAUTHENTICATED -> 401; case FORBIDDEN -> 403; case PROVIDER_UNAVAILABLE -> 503; };
        return error(status, failure.reason().name().toLowerCase(Locale.ROOT), status == 503
            ? "Account verification is temporarily unavailable." : "Sign in with a confirmed account to continue.");
    }
    private ResponseEntity<String> error(int status, String code, String message) {
        return json(status, Map.of("version", 1, "requestId", UUID.randomUUID().toString(),
            "error", Map.of("code", code, "message", message, "retryable", status == 503)));
    }
    private ResponseEntity<String> json(int status, Object body) {
        return ResponseEntity.status(status).header("Cache-Control", "no-store").contentType(MediaType.APPLICATION_JSON).body(contract.response(body));
    }
}
