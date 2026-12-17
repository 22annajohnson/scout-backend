package com.scout.backend.presentation.swipe;

import com.scout.backend.domain.account.*;
import com.scout.backend.domain.swipe.SwipeFailure;
import com.scout.backend.infrastructure.swipe.JdbcConversationRepository;
import com.scout.backend.presentation.registry.PresentationRegistry;
import java.io.IOException;
import java.util.*;
import javax.sql.DataSource;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/v1/matches/{matchId}/messages")
public final class MessageController {
    private final VerifiedAccountService accounts;
    private final JdbcConversationRepository repository;
    private final MessageContract contract = new MessageContract();

    public MessageController(VerifiedAccountService accounts, ObjectProvider<DataSource> source) throws IOException {
        this.accounts = accounts;
        var db = source.getIfAvailable();
        repository = db == null ? null : new JdbcConversationRepository(db);
    }

    private UUID actor(Jwt jwt, String capability) {
        if (!"messages-v1".equals(capability)) throw new SwipeFailure("unsupported_capability");
        return accounts.requireVerifiedAccount(UUID.fromString(jwt.getSubject()),jwt.getTokenValue());
    }

    private JdbcConversationRepository store() {
        if (repository == null) throw new SwipeFailure("storage_unavailable");
        return repository;
    }

    @GetMapping
    ResponseEntity<String> history(@AuthenticationPrincipal Jwt jwt, @PathVariable String matchId,
            @RequestHeader(value="X-Scout-Capabilities",required=false) String capability,
            @RequestHeader(value="X-Scout-Components",required=false) String components,
            @RequestParam(required=false) String before) {
        UUID actor = actor(jwt,capability), match = contract.id(matchId);
        if (!PresentationRegistry.VERSION.equals(components)) throw new SwipeFailure("unsupported_capability");
        Long cursor = before == null ? null : contract.sequence(before);
        return result(actor,match,contract.history(store().history(actor,match,cursor)));
    }

    @PostMapping(consumes=MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<String> send(@AuthenticationPrincipal Jwt jwt, @PathVariable String matchId,
            @RequestHeader(value="X-Scout-Capabilities",required=false) String capability, @RequestBody String body) {
        UUID actor = actor(jwt,capability), match = contract.id(matchId);
        var input = contract.request(body,false);
        var message = store().send(actor,match,contract.id(input.get("clientMessageId").asText()),input.get("text").asText());
        return result(actor,match,Map.of("message",contract.message(message)));
    }

    @PostMapping(value="/read",consumes=MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<String> read(@AuthenticationPrincipal Jwt jwt, @PathVariable String matchId,
            @RequestHeader(value="X-Scout-Capabilities",required=false) String capability, @RequestBody String body) {
        UUID actor = actor(jwt,capability), match = contract.id(matchId);
        long through = contract.request(body,true).get("throughSequence").longValue();
        return result(actor,match,Map.of("readThrough",store().read(actor,match,through)));
    }

    private ResponseEntity<String> result(UUID user, UUID match, Map<String,Object> fields) {
        var result = new LinkedHashMap<>(fields);
        result.put("userId",user);
        result.put("matchId",match);
        return json(200,"result",result);
    }

    private ResponseEntity<String> json(int status, String key, Object body) {
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).contentType(MediaType.APPLICATION_JSON)
            .body(contract.response(Map.of("version",1,"requestId",UUID.randomUUID().toString(),key,body)));
    }

    @ExceptionHandler(AccountAccessException.class)
    ResponseEntity<String> account(AccountAccessException failure) {
        return error(new SwipeFailure(failure.reason().name().toLowerCase(Locale.ROOT)));
    }

    @ExceptionHandler(SwipeFailure.class)
    ResponseEntity<String> error(SwipeFailure failure) {
        int status = switch(failure.code()) {
            case "unauthenticated" -> 401;
            case "forbidden" -> 403;
            case "match_not_found" -> 404;
            case "idempotency_conflict" -> 409;
            case "unsupported_capability" -> 426;
            case "invalid_input" -> 422;
            default -> 503;
        };
        String copy = switch(status) {
            case 404 -> "This conversation is no longer available.";
            case 503 -> "Messages are temporarily unavailable. Please try again.";
            case 401,403 -> "Sign in with a confirmed account to continue.";
            case 426 -> "Update Scout to use Messages.";
            default -> "This request could not be accepted.";
        };
        return json(status,"error",Map.of("code",failure.code(),"retryable",status==503,"message",copy));
    }
}
