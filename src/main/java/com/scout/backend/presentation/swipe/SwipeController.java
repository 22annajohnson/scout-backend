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
    static int expansion(jakarta.servlet.http.HttpServletRequest request) {
        var expand = request.getHeader("X-Scout-Expand");
        var limit = request.getHeader("X-Scout-Expansion-Miles");
        if (expand == null && limit == null) return 0;
        if (!"true".equals(expand) || Collections.list(request.getHeaders("X-Scout-Expand")).size() != 1
                || Collections.list(request.getHeaders("X-Scout-Expansion-Miles")).size() > 1)
            throw new SwipeFailure("invalid_input");
        if (limit == null) return 62;
        if (!limit.matches("[1-9]|[1-5][0-9]|6[0-2]")) throw new SwipeFailure("invalid_input");
        return Integer.parseInt(limit);
    }
    @GetMapping("/v1/swipe/candidates")
    ResponseEntity<byte[]> candidates(@AuthenticationPrincipal Jwt jwt,
            @RequestHeader(value="X-Scout-Capabilities",required=false) String capability,@RequestHeader(value="X-Scout-Components",required=false)String components, jakarta.servlet.http.HttpServletRequest request) {
        var actor = actor(jwt, capability);
        var week = AvailabilityOverlap.Mode.from(Collections.list(request.getHeaders("X-Scout-Availability")));
        var page = repository.page(actor, expansion(request));
        var response = ResponseEntity.ok().header("Cache-Control","no-store");
        if (page.radiusMiles() != null) response.header("X-Scout-Radius-Miles", page.radiusMiles().toString());
        if (page.offerExpansion()) response.header("X-Scout-Expansion-Miles", "62");
        return response.contentType(MediaType.APPLICATION_JSON).body(contract.encode(contract.deck(actor, page.candidates(), UUID.randomUUID().toString(),week),components!=null,week));
    }
    @PostMapping(value="/v1/swipe/actions", consumes=MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<byte[]> submit(@AuthenticationPrincipal Jwt jwt,
            @RequestHeader(value="X-Scout-Capabilities",required=false) String capability, @RequestBody String body, jakarta.servlet.http.HttpServletRequest request) {
        var actor = actor(jwt, capability);
        return json(200, contract.envelope(UUID.randomUUID().toString(), repository.submit(actor, contract.command(body), expansion(request))));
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
    ResponseEntity<byte[]> failure(SwipeFailure failure) {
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
    ResponseEntity<byte[]> accountFailure(AccountAccessException failure) {
        int status = switch (failure.reason()) { case UNAUTHENTICATED -> 401; case FORBIDDEN -> 403; case PROVIDER_UNAVAILABLE -> 503; };
        return error(status, failure.reason().name().toLowerCase(Locale.ROOT), status == 503
            ? "Account verification is temporarily unavailable." : "Sign in with a confirmed account to continue.");
    }
    private ResponseEntity<byte[]> error(int status, String code, String message) {
        return json(status, Map.of("version", 1, "requestId", UUID.randomUUID().toString(),
            "error", Map.of("code", code, "message", message, "retryable", status == 503)));
    }
    private ResponseEntity<byte[]> json(int status, Object body) {
        return ResponseEntity.status(status).header("Cache-Control", "no-store").contentType(MediaType.APPLICATION_JSON).body(contract.encode(body,false,AvailabilityOverlap.Mode.NONE));
    }
}
