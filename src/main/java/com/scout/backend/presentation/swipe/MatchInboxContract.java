package com.scout.backend.presentation.swipe;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.*;
import com.scout.backend.presentation.swipe.MatchInboxComposer.*;
import com.scout.backend.presentation.registry.PresentationNode;
import com.scout.backend.presentation.composition.Components.Notice;
import com.fasterxml.jackson.core.json.JsonWriteFeature;
import com.scout.backend.domain.swipe.*;
import java.io.IOException;
import java.util.*;

public final class MatchInboxContract {
    private final ObjectMapper mapper=new ObjectMapper().enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
        .enable(JsonWriteFeature.COMBINE_UNICODE_SURROGATES_IN_UTF8.mappedFeature())
        .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    public MatchInboxRepository.Ack ack(String body){
        try{
            if(body.length()>128)throw new IllegalArgumentException();
            var value=mapper.readTree(body);
            if(value==null||!value.isObject()||value.size()!=1||!value.path("kind").isTextual())throw new IllegalArgumentException();
            return MatchInboxRepository.Ack.valueOf(value.path("kind").asText());
        }catch(IOException|IllegalArgumentException failure){throw new SwipeFailure("invalid_input");}
    }

    // Full wire grammars run against the encoded bytes in CheckedInboxContract.
    public byte[] encode(Object body,boolean shared){
        if (!(body instanceof Map<?,?> envelope)) throw new IllegalArgumentException("Invalid inbox envelope");
        require(envelope.size()==3 && Integer.valueOf(1).equals(envelope.get("version")));
        require(envelope.get("requestId") instanceof String);
        text((String)envelope.get("requestId"),80);
        if (envelope.get("result") instanceof MatchInboxController.PageView page) {
            require(page.userId()!=null && page.events().size()<=20 && page.notifications().size()<=5);
            var events=new HashMap<UUID,EventView>();
            for(var event:page.events()){
                checkEvent(event);
                require(events.put(event.eventId(),event)==null);
            }
            var notifications=new HashSet<UUID>();
            for(var event:page.notifications()){
                checkEvent(event);
                require(event.bannerPending() && notifications.add(event.eventId()));
                require(!events.containsKey(event.eventId()) || events.get(event.eventId()).equals(event));
            }
            require(page.nextCursor()==null || page.events().size()==20 &&
                page.nextCursor().equals(page.events().getLast().eventId()));
            var screen=page.screen();
            require(screen.components().size()==1 && screen.requestId().equals(envelope.get("requestId")));
            new Bounds(events.keySet(),shared).visit(screen.components().getFirst(),1);
        } else if (envelope.get("result") instanceof Map<?,?> result) {
            require(result.get("userId") instanceof UUID);
            if(result.get("event") instanceof EventView event){require(result.size()==2);checkEvent(event);}
            else require(result.size()==3 && result.get("eventId") instanceof UUID && result.get("kind") instanceof MatchInboxRepository.Ack);
        } else if(envelope.get("error") instanceof Map<?,?> error){
            require(error.size()==3 && error.get("retryable") instanceof Boolean && error.get("message") instanceof String);
            text((String)error.get("message"),240);
            require(Set.of("invalid_input","unsupported_capability","match_not_found","photo_not_found",
                "storage_unavailable","unauthenticated","forbidden","provider_unavailable").contains(error.get("code")));
        } else throw new IllegalArgumentException("Invalid inbox envelope");
        try{
            byte[] bytes=mapper.writeValueAsBytes(body);
            require(bytes.length<=262144);
            return bytes;
        }catch(IOException failure){throw new IllegalStateException(failure);}
    }
    private static void require(boolean valid){
        if(!valid)throw new IllegalArgumentException("Invalid match inbox response");
    }
    private static void text(String value,int limit){
        require(value!=null && !value.isEmpty() && value.codePointCount(0,value.length())<=limit);
    }
    private static void checkEvent(EventView e){
        require(e.eventId()!=null && e.matchId()!=null && e.peerCandidateId()!=null);
        require(e.bannerPending()==(e.banner()!=null) && !(e.bannerPending() && e.celebrationPending()));
        require(e.available() || e.photoId()==null && !e.celebrationPending());
        text(e.createdAt(),40);
        java.time.Instant.parse(e.createdAt());
        var b=e.banner();
        if(b!=null){
            text(b.category(),80);text(b.title(),240);text(b.detail(),240);
            text(b.openLabel(),240);text(b.dismissLabel(),240);
        }
    }

    private static final class Bounds {
        private final Set<UUID> events;
        private final boolean shared;
        private final Set<String> ids=new HashSet<>();
        private final Set<UUID> rows=new HashSet<>();
        private boolean header;
        Bounds(Set<UUID> events,boolean shared){this.events=events;this.shared=shared;}

        void visit(PresentationNode node,int depth){
            require(depth<=6 && ids.add(node.id()) && ids.size()<=100);
            require(node.id().matches("[a-z][a-zA-Z0-9_.-]{0,79}"));
            require((depth==1)==(node instanceof Root));
            if(node instanceof Root root){
                require("sessionVerified".equals(root.parameters().requiredNativeState()));
                children(root.components(),16,depth);
            }else if(node instanceof Header h){
                require(depth==2 && !header);
                header=true;
                text(h.parameters().title(),80);text(h.parameters().unreadLabel(),80);
            }else if(node instanceof Row row){
                var p=row.parameters();
                require(events.contains(p.eventId()) && rows.add(p.eventId()));
                require("native".equals(p.action().kind()) && "matches.open".equals(p.action().operation())
                    && p.eventId().equals(p.action().eventId()));
                text(p.name(),80);text(p.preview(),240);text(p.context(),80);
                text(p.timeLabel(),80);text(p.accessibilityLabel(),240);
            }else if(node instanceof MatchInboxComposer.Stack stack){
                children(stack.components(),12,depth);
            }else if(node instanceof Text t){
                text(t.parameters().text(),240);
            }else if(shared && node instanceof Notice notice){
                text(notice.parameters().title(),80);text(notice.parameters().detail(),240);
            }else if(shared && node instanceof SwipeComponents.StatGrid grid){
                var items=grid.parameters().items();
                require(grid.parameters().columns()==3 && !items.isEmpty() && items.size()<=3);
                var keys=new HashSet<String>();
                for(var item:items){
                    require(keys.add(item.id()) && item.id().matches("[a-z][a-zA-Z0-9_.-]{0,79}"));
                    text(item.label(),80);text(item.value(),80);
                }
            }else throw new IllegalArgumentException("Unsupported inbox component");
        }
        private void children(List<? extends PresentationNode> nodes,int limit,int depth){
            require(!nodes.isEmpty() && nodes.size()<=limit);
            for(var child:nodes)visit(child,depth+1);
        }
    }
}
