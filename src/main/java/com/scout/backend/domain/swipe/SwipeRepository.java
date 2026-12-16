package com.scout.backend.domain.swipe;

import java.util.List;
import java.util.UUID;

/** Actor identity always comes from verified access-token context, never request JSON. */
public interface SwipeRepository {
    record Photo(UUID id, String accessibilityLabel) {}
    record Candidate(UUID id, String name, int age, String introduction, String sportLabel,
                     boolean developmentProfile, List<Photo> photos, boolean incomingLike, ProfileDetails details) {
        public Candidate(UUID id,String name,int age,String introduction,String sportLabel,boolean developmentProfile,List<Photo> photos,boolean incomingLike) {
            this(id,name,age,introduction,sportLabel,developmentProfile,photos,incomingLike,null);
        }
        public Candidate { photos = List.copyOf(photos); }
        public Candidate(UUID id, String name, int age, String introduction, String sportLabel,
                         boolean developmentProfile, List<Photo> photos) {
            this(id, name, age, introduction, sportLabel, developmentProfile, photos, false);
        }
    }
    record ProfileDetails(com.scout.backend.domain.profile.ProfileDraft profile,double distanceMiles,
        List<com.scout.backend.domain.availability.WeeklyAvailability.Interval> overlap,java.time.ZoneId viewerZone,
        List<com.scout.backend.domain.availability.WeeklyAvailability.Interval> viewerWindows, java.time.Instant asOf, boolean weekVisible, String headline) {}
    enum Decision { pass, like }
    record Command(UUID idempotencyKey, UUID candidateId, Decision decision) {}
    record Receipt(UUID userId, UUID idempotencyKey, UUID candidateId, Decision decision,
                   String outcome, String matchStatus, UUID matchId) {
        public static Receipt saved(UUID actor, Command command) {
            return new Receipt(actor, command.idempotencyKey(), command.candidateId(),
                command.decision(), "saved", "none", null);
        }
    }
    record Page(List<Candidate> candidates, boolean offerExpansion, Integer radiusMiles) {}
    default Page page(UUID actor, int miles) {
        if (miles != 0) throw new SwipeFailure("invalid_input");
        return new Page(candidates(actor), false, null);
    }
    default Receipt submit(UUID actor, Command command, int miles) {
        if (miles != 0) throw new SwipeFailure("invalid_input");
        return submit(actor, command);
    }
    List<Candidate> candidates(UUID actor);
    Receipt submit(UUID actor, Command command);
    byte[] photo(UUID actor, UUID candidate, UUID photo);
}
