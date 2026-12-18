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
public final class MatchInboxController {
    private final VerifiedAccountService accounts;
    private final MatchInboxRepository repository;
    private final MatchInboxContract contract;
    private final boolean registryDemo;
    private final MatchInboxComposer composer=new MatchInboxComposer();
    public MatchInboxController(VerifiedAccountService accounts,MatchInboxRepository repository,@org.springframework.beans.factory.annotation.Value("${scout.presentation.registry-demo:false}")boolean registryDemo)throws IOException{
        this.accounts=accounts;this.repository=repository;this.registryDemo=registryDemo;this.contract=new MatchInboxContract();
    }
    public record PageView(UUID userId,List<MatchInboxComposer.EventView> events,List<MatchInboxComposer.EventView> notifications,
        UUID nextCursor,MatchInboxComposer.Document screen,Map<String,String> messages,
        @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL) InboxOverview overview,
        @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL) List<MatchInboxRepository.Invite> invites){
        public PageView(UUID userId,List<MatchInboxComposer.EventView> events,List<MatchInboxComposer.EventView> notifications, UUID nextCursor,MatchInboxComposer.Document screen,Map<String,String> messages,InboxOverview overview){
            this(userId,events,notifications,nextCursor,screen,messages,overview,null);
        }
        public PageView(UUID userId,List<MatchInboxComposer.EventView> events,List<MatchInboxComposer.EventView> notifications,
                        UUID nextCursor,MatchInboxComposer.Document screen,Map<String,String> messages){
            this(userId,events,notifications,nextCursor,screen,messages,null);
        }
    }
    @GetMapping("/v1/matches")
    ResponseEntity<byte[]> page(@AuthenticationPrincipal Jwt jwt,
        @RequestHeader(value="X-Scout-Inbox",required=false)String inbox,
        @RequestHeader(value="X-Scout-Capabilities",required=false)String capability,@RequestHeader(value="X-Scout-Components",required=false)String components,@RequestParam(required=false)String cursor,@RequestParam(required=false)String focus){
        boolean messaging="messages-v1".equals(capability);
        UUID actor=messaging ? verified(jwt) : actor(jwt,capability);
        if(cursor!=null&&focus!=null)throw new SwipeFailure("invalid_input");
        UUID after=cursor==null?null:id(cursor), target=focus==null?null:id(focus);
        var page=messaging?repository.messages(actor,after,target):repository.page(actor,after,target,false);
        var previews=messaging?page.previews():null;
        String request=UUID.randomUUID().toString();
        return json(200,Map.of("version",1,"requestId",request,"result",new PageView(actor,
            page.events().stream().map(e->composer.event(e,previews)).toList(),page.notifications().stream().map(e->composer.event(e,previews)).toList(),
            page.nextCursor(),composer.compose(page.events(),request,components!=null&&registryDemo),composer.messages(),
            messaging ? InboxOverview.forHeader("overview-v3".equals(inbox)?"overview-v2":inbox) : null,
            messaging && "overview-v3".equals(inbox)?page.invites():null)),components!=null);
    }
    @GetMapping("/v1/matches/{matchId}")
    ResponseEntity<byte[]> detail(@AuthenticationPrincipal Jwt jwt,
        @RequestHeader(value="X-Scout-Capabilities",required=false)String capability,@PathVariable String matchId){
        UUID actor=actor(jwt,capability);
        return result(Map.of("userId",actor,"event",composer.event(repository.detail(actor,id(matchId)))));
    }
    @PostMapping(value="/v1/matches/{eventId}/ack",consumes=MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<byte[]> ack(@AuthenticationPrincipal Jwt jwt,
        @RequestHeader(value="X-Scout-Capabilities",required=false)String capability,@PathVariable String eventId,@RequestBody String body){
        UUID actor=actor(jwt,capability),event=id(eventId);var kind=contract.ack(body);repository.acknowledge(actor,event,kind);
        return result(Map.of("userId",actor,"eventId",event,"kind",kind));
    }
    @GetMapping("/v1/matches/{matchId}/photos/{photoId}")
    ResponseEntity<byte[]> photo(@AuthenticationPrincipal Jwt jwt,
        @RequestHeader(value="X-Scout-Capabilities",required=false)String capability,@PathVariable String matchId,@PathVariable String photoId){
        UUID actor=actor(jwt,capability);
        return ResponseEntity.ok().header("Cache-Control","no-store").header("X-Content-Type-Options","nosniff")
            .contentType(MediaType.IMAGE_JPEG).body(repository.photo(actor,id(matchId),id(photoId)));
    }
    private UUID actor(Jwt jwt,String capability){
        if(!"match-inbox-v1".equals(capability))throw new SwipeFailure("unsupported_capability");
        return verified(jwt);
    }
    private UUID verified(Jwt jwt){
        return accounts.requireVerifiedAccount(UUID.fromString(jwt.getSubject()),jwt.getTokenValue());
    }
    private UUID id(String value){
        if(!value.matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}"))throw new SwipeFailure("invalid_input");
        return UUID.fromString(value);
    }
    private ResponseEntity<byte[]> result(Object value){return json(200,Map.of("version",1,"requestId",UUID.randomUUID().toString(),"result",value));}
    private ResponseEntity<byte[]> json(int status,Object value){return json(status,value,false);}
    private ResponseEntity<byte[]> json(int status,Object value,boolean shared){return ResponseEntity.status(status).header("Cache-Control","no-store").contentType(MediaType.APPLICATION_JSON).body(contract.encode(value,shared));}
    @ExceptionHandler(SwipeFailure.class)
    ResponseEntity<byte[]> failure(SwipeFailure failure){
        int status=switch(failure.code()){case "storage_unavailable"->503;case "unsupported_capability"->426;case "match_not_found","photo_not_found"->404;default->422;};
        String message=switch(status){case 503->"Your matches are temporarily unavailable. Please try again.";case 426->"Update Scout to see your matches.";case 404->"This match or photo is no longer available.";default->"This request could not be accepted.";};
        return error(status,failure.code(),message);
    }
    @ExceptionHandler(AccountAccessException.class)
    ResponseEntity<byte[]> accountFailure(AccountAccessException failure){
        int status=switch(failure.reason()){case UNAUTHENTICATED->401;case FORBIDDEN->403;case PROVIDER_UNAVAILABLE->503;};
        return error(status,failure.reason().name().toLowerCase(Locale.ROOT),status==503?"Account verification is temporarily unavailable.":"Sign in with a confirmed account to continue.");
    }
    private ResponseEntity<byte[]> error(int status,String code,String message){return json(status,Map.of("version",1,"requestId",UUID.randomUUID().toString(),"error",Map.of("code",code,"message",message,"retryable",status==503)));}
}
