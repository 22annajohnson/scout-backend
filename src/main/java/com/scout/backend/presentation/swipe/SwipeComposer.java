package com.scout.backend.presentation.swipe;

import com.scout.backend.domain.swipe.SwipeRepository.Candidate;
import com.scout.backend.presentation.composition.Components.Template;
import com.scout.backend.presentation.composition.Components.Presentation;
import com.scout.backend.presentation.composition.Components.Padding;
import com.scout.backend.presentation.composition.Components.Color;
import com.scout.backend.presentation.composition.Components.Alignment;
import com.scout.backend.presentation.swipe.SwipeComponents.*;
import java.util.*;

public final class SwipeComposer {
    static String distanceLabel(double miles) {
        return miles < 1 ? "Less than 1 mi away" : Math.round(miles) + " mi away";
    }
    private final boolean demoPreview;
    public SwipeComposer() { this(false); }
    public SwipeComposer(boolean demoPreview) { this.demoPreview = demoPreview; }
    public Document compose(Candidate candidate, String requestId) {
        return compose(candidate, requestId, AvailabilityOverlap.Mode.NONE);
    }
    public Document compose(Candidate candidate, String requestId, AvailabilityOverlap.Mode week) {
        var identity = new Identity("profile.identity", new IdentityParameters(candidate.name(), candidate.age(),
            null, candidate.sportLabel(), candidate.details()==null?null:skill(candidate.details().profile().skill())), null);
        var children = new ArrayList<Node>();
        children.add(new Gallery("profile.photos", new GalleryParameters(candidate.photos().stream()
            .map(photo -> new Photo(photo.id(), photo.accessibilityLabel())).toList(), candidate.details()==null?null:distanceLabel(candidate.details().distanceMiles())), List.of(identity), null));
        var body = new ArrayList<Node>();
        body.add(new Vibe("profile.vibe", new VibeParameters("YOUR MATCH VIBE", "A new player to discover",
            "Player feedback is not available yet.", null, null, List.of()), null));
        body.add(new SwipeComponents.Stack("profile.availability",new StackParameters("regular"),List.of(
            new Text("availability.label",new TextParameters("AVAILABILITY OVERLAP","label"),null),
            new Text("availability.title",new TextParameters("Availability not shared","headline"),primaryText()),
            new Text("availability.detail",new TextParameters("Shared times are unavailable. Availability has not been added.","body"),null)),
            new Presentation(null,null,null,Color.GLASS,Color.BORDER,Padding.all(16),12,null)));
        body.add(new Text("profile.court.title",new TextParameters("On the court","headline"),primaryText()));
        body.add(new StatGrid("profile.court.stats",new StatGridParameters(3,List.of(
            new Stat("format","Format","Not shared"),new Stat("games","Games played","Unavailable"),
            new Stat("attendance","Attendance","Unavailable"))),null));
        body.add(new Text("profile.highlights.title",new TextParameters("Player highlights","headline"),primaryText()));
        body.add(new IconRows("profile.highlights",new IconRowsParameters(List.of(
            new IconRow("reliability","shield","Reliability unavailable","Attendance information is not available yet."),
            new IconRow("games","shield","Game history unavailable","Community game history is not available yet."),
            new IconRow("style","shield","Playing style not shared","Player feedback is not available yet."))),null));
        body.add(new SwipeComponents.Stack("profile.about",new StackParameters("compact"),List.of(
            new Text("about.title",new TextParameters("A little more about " + candidate.name(),"headline"),primaryText()),
            new Text("about.detail",new TextParameters(candidate.introduction()==null?"No introduction shared yet.":candidate.introduction(),"body"),
                new Presentation(Color.SECONDARY,null,null,null,null,null,null,null))),null));
        body.add(new Text("profile.score",new TextParameters("Scout score unavailable","caption"),null));
        if(candidate.details()!=null) {
            var detail=candidate.details();var profile=detail.profile();
            String times=detail.viewerZone()==null?"Add your availability to see shared times.":detail.overlap().isEmpty()?"No shared times in the next seven days.":detail.overlap().stream().limit(3).map(interval->java.time.format.DateTimeFormatter.ofPattern("EEE h:mm a",Locale.US).withZone(detail.viewerZone()).format(interval.start())+"–"+java.time.format.DateTimeFormatter.ofPattern("h:mm a",Locale.US).withZone(detail.viewerZone()).format(interval.end())).collect(java.util.stream.Collectors.joining(" · "))+" ("+detail.viewerZone().getId()+")";
            body.set(0,new SwipeComponents.Stack("profile.vibe",new StackParameters("compact"),List.of(
                new Text("vibe.label",new TextParameters("YOUR MATCH VIBE","label"),
                    new Presentation(Color.MINT,null,null,null,null,null,null,null)),
                new Text("vibe.title",new TextParameters(detail.headline(),"headline"),primaryText())),null));
            body.set(1,new SwipeComponents.Stack("profile.availability",new StackParameters("regular"),List.of(new Text("availability.label",new TextParameters("AVAILABILITY OVERLAP","label"),null),new Text("availability.title",new TextParameters(detail.overlap().isEmpty()?"Find your next time":"Time to play together","headline"),primaryText()),new Text("availability.detail",new TextParameters(times,"body"),null)),new Presentation(null,null,null,Color.GLASS,Color.BORDER,Padding.all(16),12,null)));
            body.set(5,new IconRows("profile.highlights",new IconRowsParameters(List.of(new IconRow("experience","shield",skill(profile.skill()),"Experience shared by this player."),new IconRow("preference","shield",profile.intensity().equals("goodCompany")?"Good company":"A challenge","Their preferred game intensity."),new IconRow("lookingFor","shield","Looking for",profile.intents().stream().sorted().map(this::intent).collect(java.util.stream.Collectors.joining(" · "))))),null));
        }
        // Explicit opt-in and administrator-owned fictional marker are both required.
        if (demoPreview && candidate.developmentProfile() && candidate.details()==null) {
            body.set(0, new Vibe("profile.vibe", new VibeParameters("YOUR MATCH VIBE · DEMO",
                "Friendly rallies, good company", "Fictional sample feedback for previewing Scout.",
                "SAMPLE TRAITS", "Illustrative values — not player reviews", List.of(
                    new Trait("Energy", "Up for a lively game", 4.8, "mint"),
                    new Trait("Competition", "Friendly challenge", 3.2, "blue"),
                    new Trait("Social", "Enjoys meeting players", 4.6, "violet"))), null));
            body.set(1, new SwipeComponents.Stack("profile.availability", new StackParameters("regular"), List.of(
                new Text("availability.label", new TextParameters("AVAILABILITY · DEMO", "label"), null),
                new Text("availability.title", new TextParameters("Saturday morning", "headline"), primaryText()),
                new Text("availability.detail", new TextParameters("Fictional sample: 9–11 AM. This is not a calculated overlap or a booking.", "body"), null)),
                new Presentation(null,null,null,Color.GLASS,Color.BORDER,Padding.all(16),12,null)));
            body.set(3, new StatGrid("profile.court.stats", new StatGridParameters(3, List.of(
                new Stat("format", "Demo format", "Doubles"), new Stat("games", "Demo games", "24"),
                new Stat("attendance", "Demo attendance", "96%"))), null));
            body.set(5, new IconRows("profile.highlights", new IconRowsParameters(List.of(
                new IconRow("reliability", "shield", "Reliable teammate · demo", "Illustrative attendance highlight, not verified history."),
                new IconRow("games", "shield", "Regular on the court · demo", "Fictional activity sample for the card layout."),
                new IconRow("style", "shield", "Welcoming player · demo", "Sample feedback only; no community reviews exist."))), null));
        }
        if (candidate.developmentProfile()) body.add(new Text("profile.development",
            new TextParameters("Fictional development profile — for testing Scout only.", "caption"), null));
        if (week != AvailabilityOverlap.Mode.NONE) body.set(1, AvailabilityOverlap.compose(candidate.details(), week));
        children.add(new SwipeComponents.Stack("profile.body", new StackParameters("regular"), List.copyOf(body),
            new Presentation(null,null,null,null,null,new Padding(8,24,24,24),16,null)));
        var card = new Card("profile.card", new CardParameters(candidate.id(), "sessionVerified", candidate.developmentProfile(),
            new Action("submit", "pass"), new Action("submit", "like")), List.copyOf(children), null);
        return new Document(1, requestId, new Template("swipe.profile", 1), List.of(card));
    }
    private String skill(String value){return switch(value){case "justStarting"->"Just starting";case "gettingComfortable"->"Getting comfortable";default->"Confident";};}
    private String intent(String value){return switch(value){case "regularPartner"->"A regular partner";case "pickupGames"->"Pickup games";case "learnTogether"->"Learn together";default->"Tournaments";};}
    private Presentation primaryText() { return new Presentation(Color.PRIMARY,null,null,null,null,null,null,null); }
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
            Map.entry("keepSwiping", "Keep swiping"),
            Map.entry("discardPending", "Discard unsaved choice"));
    }
    public Document matchPresentation(Candidate candidate, String requestId) {
        var keep = new Action("native", "swipe.keepSwiping");
        var centered = new Presentation(null,null,null,null,null,null,10,Alignment.CENTER);
        var heading = new SwipeComponents.Stack("match.heading", new StackParameters("compact"), List.of(
            new Text("match.eyebrow", new TextParameters("IT’S MUTUAL", "label"),
                new Presentation(Color.MINT,null,null,null,null,null,null,Alignment.CENTER)),
            new Text("match.title", new TextParameters("You’re a match.", "display"), centered),
            new Text("match.detail", new TextParameters("You and " + candidate.name() + " both want to play.", "body"),
                new Presentation(Color.SECONDARY,null,null,null,null,null,null,Alignment.CENTER))), centered);
        var shared = new SwipeComponents.Stack("match.sport", new StackParameters("compact", "play"), List.of(
            new Text("match.sport.title", new TextParameters(candidate.sportLabel() + ", anyone?", "headline"), null),
            new Text("match.sport.detail", new TextParameters("You both want to play " + candidate.sportLabel() + ".", "body"), null)),
            new Presentation(null,null,null,null,null,Padding.all(16),3,null));
        var root = new MatchScreen("match.screen", new MatchScreenParameters(candidate.id(), "matchConfirmed"), List.of(
            new MatchHeader("match.header", new MatchHeaderParameters("SCOUT", "white",100,new Close("Close match",keep)), null),
            heading,
            new MatchPortraits("match.portraits", new MatchPortraitsParameters("You","READY TO PLAY",candidate.name(),
                candidate.sportLabel(),candidate.photos().getFirst().id()),null),
            shared,
            new MatchActions("match.actions",new MatchActionsParameters(new MatchButton("Keep swiping",keep,null)),null)),
            new Presentation(null,null,null,Color.CANVAS,null,new Padding(32,24,32,24),24,null));
        return new Document(1,requestId,new Template("swipe.match",1),List.of(root));
    }
}
