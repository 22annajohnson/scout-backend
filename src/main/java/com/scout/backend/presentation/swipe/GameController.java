package com.scout.backend.presentation.swipe;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.*;
import com.scout.backend.domain.account.*;
import com.scout.backend.domain.swipe.SwipeFailure;
import com.scout.backend.infrastructure.swipe.JdbcGameRepository;
import com.scout.backend.infrastructure.swipe.JdbcGameRepository.*;
import java.time.Instant;
import java.util.*;
import javax.sql.DataSource;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/v1/matches/{matchId}/games")
public final class GameController {
    private final VerifiedAccountService accounts;
    private final JdbcGameRepository games;
    private static final ObjectMapper JSON = new ObjectMapper()
        .enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
        .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    private static final Map<String,String> COPY = Map.ofEntries(
        Map.entry("propose","Propose a game"),
        Map.entry("accept","Accept"),
        Map.entry("decline","Decline"),
        Map.entry("pending","Game proposed"),
        Map.entry("confirmed","Game confirmed"),
        Map.entry("declined","Game declined"),
        Map.entry("reminder","Your game starts soon"),
        Map.entry("busy","That time is no longer available."),
        Map.entry("tools","Game tools"),
        Map.entry("date","Date"),
        Map.entry("time","Time"),
        Map.entry("duration","Duration in minutes"),
        Map.entry("court","Court"),
        Map.entry("cancel","Cancel"),
        Map.entry("retry","Retry"),
        Map.entry("sheetTitle","Propose a singles game"),
        Map.entry("closeLabel","Close game tools"),
        Map.entry("loadFailed","Unable to load games."),
        Map.entry("saveFailed","Unable to save your game."),
        Map.entry("unavailable","Scheduling is unavailable for this match."),
        Map.entry("invalidInput","Check your court, date and duration."),
        Map.entry("closed","This proposal has already been answered or expired."));
    public GameController(VerifiedAccountService accounts,ObjectProvider<DataSource> source){
        this.accounts=accounts;
        var db=source.getIfAvailable();
        games=db==null?null:new JdbcGameRepository(db);
    }

    private UUID actor(Jwt jwt,String capability){
        if(!"games-v1".equals(capability) && !"games-v2".equals(capability) && !"games-v3".equals(capability)) throw new SwipeFailure("unsupported_capability");
        UUID actor=accounts.requireVerifiedAccount(UUID.fromString(jwt.getSubject()),jwt.getTokenValue());
        if(games==null)throw new SwipeFailure("storage_unavailable");
        return actor;
    }
    private static UUID id(String raw){
        try{
            UUID value=UUID.fromString(raw);
            if(value.toString().equals(raw))return value;
        }catch(IllegalArgumentException ignored){}
        throw new SwipeFailure("invalid_input");
    }
    private static Instant time(String raw){
        try{
            if(raw.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}:00Z"))
                return Instant.parse(raw);
        }catch(java.time.DateTimeException ignored){}
        throw new SwipeFailure("invalid_input");
    }
    record Proposal(UUID gameId,Instant startsAt,int durationMinutes,String court){}
    static Proposal parse(String body){
        if(body.length()>4096)throw new SwipeFailure("invalid_input");
        try{
            var tree=JSON.readTree(body);
            var minutes=tree.path("durationMinutes");
            if(tree.size()==4 && tree.path("court").isTextual() && minutes.isIntegralNumber()
                    && minutes.canConvertToInt() && minutes.intValue()>=30 && minutes.intValue()<=180){
                String court=tree.get("court").textValue();
                if(!court.isBlank() && court.indexOf(0)<0 && court.codePointCount(0,court.length())<=120
                        && java.nio.charset.StandardCharsets.UTF_8.newEncoder().canEncode(court))
                    return new Proposal(id(tree.path("gameId").asText()),time(tree.path("startsAt").asText()),minutes.intValue(),court);
            }
        }catch(java.io.IOException ignored){}
        throw new SwipeFailure("invalid_input");
    }

    @GetMapping
    ResponseEntity<byte[]> list(@AuthenticationPrincipal Jwt jwt,@PathVariable String matchId,
            @RequestHeader(value="X-Scout-Capabilities",required=false) String capability,
            @RequestParam(required=false) String replacingGameId,
            @RequestParam(required=false) String startsAt,@RequestParam(required=false) String durationMinutes){
        UUID me=actor(jwt,capability), match=id(matchId);
        if(replacingGameId!=null) requireChanges(capability);
        if(durationMinutes!=null && !durationMinutes.matches("[0-9]{2,3}"))throw new SwipeFailure("invalid_input");
        return page(me,match,games.schedule(me,match,startsAt==null?null:time(startsAt),
            durationMinutes==null?null:Integer.valueOf(durationMinutes),!"games-v1".equals(capability),
            replacingGameId==null?null:id(replacingGameId)),capability);
    }

    @PostMapping(consumes=MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<byte[]> propose(@AuthenticationPrincipal Jwt jwt,@PathVariable String matchId,
            @RequestHeader(value="X-Scout-Capabilities",required=false) String capability,@RequestBody String body){
        UUID me=actor(jwt,capability), match=id(matchId);
        var p=parse(body);
        games.propose(me,match,p.gameId(),p.startsAt(),p.durationMinutes(),p.court());
        return page(me,match,games.schedule(me,match,null,null),capability);
    }

    @PostMapping("/{gameId}/{decision:accept|decline}")
    ResponseEntity<byte[]> respond(@AuthenticationPrincipal Jwt jwt,@PathVariable String matchId,
            @RequestHeader(value="X-Scout-Capabilities",required=false) String capability,
            @PathVariable String gameId,@PathVariable String decision){
        UUID me=actor(jwt,capability), match=id(matchId);
        games.respond(me,match,id(gameId),"accept".equals(decision));
        return page(me,match,games.schedule(me,match,null,null),capability);
    }

    private static void requireChanges(String capability){
        if(!"games-v3".equals(capability))throw new SwipeFailure("unsupported_capability");
    }

    @PostMapping(value="/{gameId}/reschedule",consumes=MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<byte[]> reschedule(@AuthenticationPrincipal Jwt jwt,@PathVariable String matchId,
            @RequestHeader(value="X-Scout-Capabilities",required=false) String capability,
            @PathVariable String gameId,@RequestBody String body){
        requireChanges(capability);
        UUID me=actor(jwt,capability), match=id(matchId);
        var p=parse(body);
        games.propose(me,match,p.gameId(),p.startsAt(),p.durationMinutes(),p.court(),id(gameId));
        return page(me,match,games.schedule(me,match,null,null),capability);
    }

    @PostMapping("/{gameId}/cancel")
    ResponseEntity<byte[]> cancel(@AuthenticationPrincipal Jwt jwt,@PathVariable String matchId,
            @RequestHeader(value="X-Scout-Capabilities",required=false) String capability,@PathVariable String gameId){
        requireChanges(capability);
        UUID me=actor(jwt,capability), match=id(matchId);
        games.cancel(me,match,id(gameId));
        return page(me,match,games.schedule(me,match,null,null),capability);
    }

    record View(UUID gameId,String startsAt,int durationMinutes,String court,boolean fromMe,String status,
                List<String> actions,String remindAt,
                @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL) String createdAt,
                @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL) String respondedAt){}
    static View view(Game game,Instant now){
        return view(game,now,false);
    }
    static View view(Game game,Instant now,boolean activity){
        boolean future=game.startsAt().isAfter(now);
        boolean respond=future && !game.fromMe() && game.status().equals("pending");
        boolean scheduled=future && game.status().equals("confirmed");
        return new View(game.gameId(),game.startsAt().toString(),game.durationMinutes(),game.court(),game.fromMe(),
            game.status(),respond?List.of("accept","decline"):List.of(),
            scheduled?game.startsAt().minusSeconds(3600).toString():null,
            activity && game.createdAt()!=null?game.createdAt().toString():null,
            activity && game.respondedAt()!=null?game.respondedAt().toString():null);
    }
    record Page(UUID userId,UUID matchId,Boolean free,List<?> games,Map<String,String> copy,
                @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL) List<String> busy){}
    static ResponseEntity<byte[]> page(UUID actor,UUID match,Schedule schedule){
        return page(actor,match,schedule,"games-v1");
    }
    static ResponseEntity<byte[]> page(UUID actor,UUID match,Schedule schedule,String capability){
        var now=Instant.now();
        if("games-v3".equals(capability)){
            var pending=new HashSet<UUID>();
            for(var g:schedule.games())if(g.replacesGameId()!=null && g.status().equals("pending") && g.startsAt().isAfter(now))
                pending.add(g.replacesGameId());
            var copy=new HashMap<>(COPY);
            copy.putAll(Map.of("reschedule","Reschedule","cancelGame","Cancel game","cancelled","Game cancelled",
                "rescheduled","Game rescheduled","replacementPending","Original time stays booked until the change is accepted."));
            var rows=schedule.games().stream().map(g->changeView(g,now,pending)).toList();
            return json(200,"result",new Page(actor,match,schedule.free(),rows,copy,schedule.busy()));
        }
        // Older clients cannot distinguish replacement proposals or terminal change states.
        return json(200,"result",new Page(actor,match,schedule.free(),schedule.games().stream()
            .filter(g->!Set.of("cancelled","rescheduled").contains(g.status()))
            .filter(g->g.replacesGameId()==null || g.status().equals("confirmed"))
            .map(g->view(g,now,"games-v2".equals(capability))).toList(),COPY,schedule.busy()));
    }

    record ChangeView(@com.fasterxml.jackson.annotation.JsonUnwrapped View game,UUID replacesGameId){}
    static ChangeView changeView(Game g,Instant now,Set<UUID> pending){
        var base=view(g,now,true);
        if(base.remindAt()!=null){
            var actions=pending.contains(g.gameId())?List.of("cancel"):List.of("reschedule","cancel");
            base=new View(base.gameId(),base.startsAt(),base.durationMinutes(),base.court(),base.fromMe(),
                base.status(),actions,base.remindAt(),base.createdAt(),base.respondedAt());
        }
        return new ChangeView(base,g.replacesGameId());
    }
    private static ResponseEntity<byte[]> json(int status,String key,Object payload){
        try{
            byte[] data=JSON.writeValueAsBytes(Map.of("version",1,"requestId",UUID.randomUUID(),key,payload));
            if(data.length>65536)throw new SwipeFailure("storage_unavailable");
            return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).contentType(MediaType.APPLICATION_JSON).body(data);
        }catch(java.io.IOException failure){throw new SwipeFailure("storage_unavailable");}
    }
    @ExceptionHandler(AccountAccessException.class)
    ResponseEntity<byte[]> account(AccountAccessException failure){
        return failure(new SwipeFailure(failure.reason().name().toLowerCase(Locale.ROOT)));
    }
    @ExceptionHandler(SwipeFailure.class)
    ResponseEntity<byte[]> failure(SwipeFailure error){
        int status=switch(error.code()){
            case "unauthenticated" -> 401;
            case "forbidden" -> 403;
            case "match_not_found" -> 404;
            case "game_busy","game_closed","idempotency_conflict" -> 409;
            case "invalid_input" -> 422;
            case "unsupported_capability" -> 426;
            default -> 503;
        };
        String message=switch(error.code()){
            case "game_busy" -> COPY.get("busy");
            case "invalid_input" -> COPY.get("invalidInput");
            case "game_closed" -> COPY.get("closed");
            default -> "Unable to schedule this game.";
        };
        return json(status,"error",Map.of("code",error.code(),"message",message,"retryable",status==503));
    }
}
