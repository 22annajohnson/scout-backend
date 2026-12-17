package com.scout.backend.presentation.swipe;

import com.scout.backend.presentation.registry.PresentationNode;
import com.fasterxml.jackson.annotation.*;
import com.scout.backend.domain.swipe.MatchInboxRepository.*;
import com.scout.backend.presentation.composition.Components.Presentation;
import com.scout.backend.presentation.composition.Components.Template;
import com.scout.backend.presentation.composition.Components.Padding;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;

/** Server-owned copy and typed, ordered composition from real participant events. */
public final class MatchInboxComposer {
    public sealed interface Node extends PresentationNode permits Root,Header,Row,Stack,Text {
        String id(); @JsonProperty("item") String item();
        @JsonProperty("version") default int version(){return 1;}
    }
    public record Gate(String requiredNativeState){}
    public record HeaderParameters(String title,String unreadLabel){}
    public record Action(String kind,String operation,UUID eventId){}
    public record RowParameters(UUID eventId,String name,String preview,String context,String timeLabel,String accessibilityLabel,Action action){}
    public record StackParameters(String spacing){}
    public record TextParameters(String text,String role){}
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Root(String id,Gate parameters,List<? extends PresentationNode> components,Presentation presentation)implements Node{public String item(){return "MatchInbox";}}
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Header(String id,HeaderParameters parameters,Presentation presentation)implements Node{public String item(){return "MatchInboxHeader";}}
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Row(String id,RowParameters parameters,Presentation presentation)implements Node{public String item(){return "MatchRow";}}
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Stack(String id,StackParameters parameters,List<? extends PresentationNode> components,Presentation presentation)implements Node{public String item(){return "Stack";}}
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Text(String id,TextParameters parameters,Presentation presentation)implements Node{public String item(){return "Text";}}
    public record Document(int version,String requestId,Template template,List<Node> components){}
    public record Banner(String category,String title,String detail,String openLabel,String dismissLabel){}
    public record EventView(UUID eventId,UUID matchId,UUID peerCandidateId,String createdAt,boolean unread,
        boolean bannerPending,boolean celebrationPending,UUID photoId,boolean available,Banner banner,@JsonIgnore Map<String,Object> extras){
        @JsonAnyGetter public Map<String,Object> fields(){return extras;}
    }
    public EventView event(Event event){return event(event,null);}
    public EventView event(Event event,Map<UUID,Preview> previews){
        var extras=new LinkedHashMap<String,Object>();
        if(previews!=null){
            Preview p=event.available()?previews.get(event.matchId()):null;
            extras.put("latestMessage",p==null?null:Map.of("clientMessageId",p.clientMessageId(),
                "sequence",p.sequence(),"fromMe",p.fromMe(),"text",p.text(),"sentAt",p.sentAt()));
            extras.put("unreadMessages",p!=null&&p.unread());
        }
        String name=event.available()?event.name():"Player unavailable";
        Banner banner=event.bannerPending()?new Banner("NEW MATCH",event.available()?"You matched with "+name:"New match",
            event.available()?"You both liked each other.":"A match is now available in Messages.","View matches","Dismiss notification"):null;
        return new EventView(event.eventId(),event.matchId(),event.peerCandidateId(),event.createdAt(),event.unread(),
            event.bannerPending(),event.celebrationPending()&&event.available(),event.photoId(),event.available(),banner,extras);
    }
    public Map<String,String> messages(){return Map.of("loading","Loading your matches…","loadFailed","Your matches could not be loaded. Please try again.",
        "retry","Try again","loadMore","Load more","emptyTitle","Your next connection starts here.",
        "emptyDetail","When you both like each other, your match will appear here.","unavailableProfile","This player is no longer available.");}
    public Document compose(List<Event> events,String requestId){return compose(events,requestId,false);}
    public Document compose(List<Event> events,String requestId,boolean registry){
        long unread=events.stream().filter(Event::unread).count();
        String unreadLabel=unread==0?"No unread matches on this page":unread+" unread on this page";
        var nodes=new ArrayList<PresentationNode>();nodes.add(new Header("matches.header",new HeaderParameters("Messages",unreadLabel),null));
        if(registry) {
            var notice=new com.scout.backend.presentation.composition.Components.Notice("matches.shared.notice",
                new com.scout.backend.presentation.composition.Components.NoticeParameters("Your new connections",
                    "Mutual likes appear here. Messaging is coming later.",com.scout.backend.presentation.composition.Components.Tone.INFO));
            var stats=new SwipeComponents.StatGrid("matches.shared.stats",new SwipeComponents.StatGridParameters(3,List.of(
                new SwipeComponents.Stat("matches","On this page",Integer.toString(events.size())),
                new SwipeComponents.Stat("unread","Unread",Long.toString(unread)))),null);
            nodes.add(new Stack("matches.shared.summary",new StackParameters("compact"),List.of(notice,stats),null));
        }
        if(events.isEmpty()){
            nodes.add(new Text("matches.empty.title",new TextParameters(messages().get("emptyTitle"),"headline"),null));
            nodes.add(new Text("matches.empty.detail",new TextParameters(messages().get("emptyDetail"),"body"),null));
        }else{
            var rows=new ArrayList<Node>();
            for(var event:events){
                String name=event.available()?event.name():"Player unavailable";
                // New means no messages exchanged, not unread. Chat sending is outside this slice.
                String context=event.available()?"New match":"Match unavailable";
                String preview=event.available()?"You both liked each other.":messages().get("unavailableProfile");
                String date=DateTimeFormatter.ofPattern("MMM d",Locale.US).withZone(ZoneOffset.UTC).format(Instant.parse(event.createdAt()));
                rows.add(new Row("match."+event.eventId(),new RowParameters(event.eventId(),name,preview,context,date,
                    name+". "+context+". "+preview,new Action("native","matches.open",event.eventId())),null));
            }
            for(int start=0;start<rows.size();start+=12)
                nodes.add(new Stack("matches.rows."+start,new StackParameters("regular"),List.copyOf(rows.subList(start,Math.min(start+12,rows.size()))),null));
        }
        return new Document(1,requestId,new Template("match_inbox",1),List.of(new Root("matches.root",new Gate("sessionVerified"),List.copyOf(nodes),
            new Presentation(null,null,null,null,null,Padding.all(16),null,null))));
    }
}
