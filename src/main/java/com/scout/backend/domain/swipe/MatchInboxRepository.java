package com.scout.backend.domain.swipe;

import java.util.*;

public interface MatchInboxRepository {
    enum Ack { banner, inbox, celebration }
    record Event(UUID eventId,UUID matchId,UUID peerCandidateId,String createdAt,
                 boolean unread,boolean bannerPending,boolean celebrationPending,
                 UUID photoId,String name,boolean available) {}
    record Preview(UUID clientMessageId,long sequence,boolean fromMe,String text,String sentAt,boolean unread) {}
    record Invite(UUID gameId, UUID matchId, String startsAt) {}
    record Page(List<Event> events,List<Event> notifications,UUID nextCursor,Map<UUID,Preview> previews,List<Invite> invites) {
        public Page(List<Event> events,List<Event> notifications,UUID nextCursor,Map<UUID,Preview> previews) {
            this(events,notifications,nextCursor,previews,List.of());
        }
        public Page(List<Event> events,List<Event> notifications,UUID nextCursor) {
            this(events,notifications,nextCursor,Map.of());
        }
    }
    default Page messages(UUID actor,UUID cursor,UUID focus) {
        return page(actor,cursor,focus,false);
    }
    Page page(UUID actor,UUID cursor,UUID focus,boolean onlyNew);
    default Page page(UUID actor,UUID cursor,boolean onlyNew){return page(actor,cursor,null,onlyNew);}
    Event detail(UUID actor,UUID match);
    void acknowledge(UUID actor,UUID event,Ack kind);
    byte[] photo(UUID actor,UUID match,UUID photo);
}
