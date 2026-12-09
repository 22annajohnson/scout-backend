package com.scout.backend.domain.swipe;

import java.util.List;
import java.util.UUID;

/** Actor identity always comes from verified access-token context, never request JSON. */
public interface SwipeRepository {
    record Photo(UUID id, String accessibilityLabel) {}
    record Candidate(UUID id, String name, int age, String introduction, String sportLabel,
                     boolean developmentProfile, List<Photo> photos) {
        public Candidate { photos = List.copyOf(photos); }
    }
    enum Decision { pass, like }
    record Command(UUID idempotencyKey, UUID candidateId, Decision decision) {}
    record Receipt(UUID userId, UUID idempotencyKey, UUID candidateId, Decision decision,
                   String outcome, String matchStatus) {
        public static Receipt saved(UUID actor, Command command) {
            return new Receipt(actor, command.idempotencyKey(), command.candidateId(),
                command.decision(), "saved", "notSupported");
        }
    }
    List<Candidate> candidates(UUID actor);
    Receipt submit(UUID actor, Command command);
    byte[] photo(UUID actor, UUID candidate, UUID photo);
}
