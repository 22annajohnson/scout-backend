package com.scout.backend.presentation.swipe;

import com.scout.backend.domain.swipe.SwipeRepository.Candidate;
import com.scout.backend.presentation.composition.Components.Template;
import com.scout.backend.presentation.composition.Components.Presentation;
import com.scout.backend.presentation.composition.Components.Padding;
import com.scout.backend.presentation.swipe.SwipeComponents.*;
import java.util.*;

public final class SwipeComposer {
    public Document compose(Candidate candidate, String requestId) {
        var identity = new Identity("profile.identity", new IdentityParameters(candidate.name(), candidate.age(),
            candidate.introduction(), candidate.sportLabel(), null), null);
        var children = new ArrayList<Node>();
        children.add(new Gallery("profile.photos", new GalleryParameters(candidate.photos().stream()
            .map(photo -> new Photo(photo.id(), photo.accessibilityLabel())).toList(), null), List.of(identity), null));
        var body = new ArrayList<Node>();
        body.add(new Vibe("profile.vibe", new VibeParameters("YOUR MATCH VIBE", "A new player to discover",
            "Player feedback is not available yet.", null, null, List.of()), null));
        if (candidate.developmentProfile()) body.add(new Text("profile.development",
            new TextParameters("Fictional development profile — for testing Scout only.", "caption"), null));
        children.add(new SwipeComponents.Stack("profile.body", new StackParameters("regular"), List.copyOf(body),
            new Presentation(null,null,null,null,null,new Padding(24,24,24,24),24,null)));
        var card = new Card("profile.card", new CardParameters(candidate.id(), "sessionVerified", candidate.developmentProfile(),
            new Action("submit", "pass"), new Action("submit", "like")), List.copyOf(children), null);
        return new Document(1, requestId, new Template("swipe.profile", 1), List.of(card));
    }
    public Map<String,String> messages() {
        return Map.ofEntries(
            Map.entry("title", "Find your next game"), Map.entry("hint", "Tap photos to browse. Scroll for details. Swipe left to pass or right to like."),
            Map.entry("loading", "Finding players…"), Map.entry("emptyTitle", "You’re all caught up"),
            Map.entry("emptyDetail", "There are no more eligible players right now. Check back later."),
            Map.entry("loadFailed", "Players could not be loaded. Please try again."),
            Map.entry("actionFailed", "Your choice could not be saved. You can retry it."),
            Map.entry("retry", "Try again"), Map.entry("pass", "Pass"), Map.entry("like", "Like"),
            Map.entry("saving", "Saving your choice…"), Map.entry("passFeedback", "PASS"),
            Map.entry("likeFeedback", "LIKE"), Map.entry("photoUnavailable", "Photo unavailable"),
            Map.entry("previousPhoto", "Previous photo"), Map.entry("nextPhoto", "Next photo"),
            Map.entry("boostUnavailable", "Boost is not available yet."),
            Map.entry("queueStorageFailed", "Your choice could not be kept safely on this device. Please try again."),
            Map.entry("pendingSaves", "Your choices are saving in the background."),
            Map.entry("retryPending", "Retry unsaved choices"),
            Map.entry("matchPending", "They liked you too. Confirming your match…"),
            Map.entry("matchConfirmed", "It’s a match!"),
            Map.entry("matchFailed", "Your match could not be confirmed. Please retry your choice."),
            Map.entry("keepSwiping", "Keep swiping"));
    }
}
