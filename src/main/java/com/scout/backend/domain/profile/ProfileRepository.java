package com.scout.backend.domain.profile;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.UUID;
public interface ProfileRepository {
    record State(UUID userId,long revision,boolean onboardingCompleted,boolean published,boolean canSwipe,String nextSection,ProfileDraft draft) {}
    State read(UUID actor);
    default State submit(UUID actor,JsonNode command) { return submit(actor, command, false); }
    State submit(UUID actor,JsonNode command,boolean publishWeek);
    State upload(UUID actor,UUID key,long expectedRevision,UUID replacement,byte[] jpeg);
    byte[] photo(UUID actor,UUID id);
}
