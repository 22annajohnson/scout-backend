package com.scout.backend.presentation.swipe;

import com.scout.backend.presentation.registry.PresentationNode;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.scout.backend.presentation.composition.Components.Presentation;
import com.scout.backend.presentation.composition.Components.Template;
import java.util.*;

/** Typed reusable nodes. Real profiles determine composition; fixtures are test-only. */
public final class SwipeComponents {
    private SwipeComponents() {}
    public record Document(int version, String requestId, Template template, List<Node> components) {}
    public sealed interface Node extends PresentationNode permits AvailabilityOverlap, Card, Gallery, Identity, Vibe, Text, Stack, MatchScreen, MatchHeader, MatchPortraits, MatchActions, StatGrid, IconRows {
        String id();
        @JsonProperty("item") String item();
        @JsonProperty("version") default int version() { return 1; }
    }
    public record Action(String kind, String operation) {}
    public record Stat(String id, String label, String value) {}
    public record StatGridParameters(int columns, List<Stat> items) {}
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record StatGrid(String id, StatGridParameters parameters, Presentation presentation) implements Node {
        public String item() { return "StatGrid"; }
    }
    public record IconRow(String id, String icon, String title, String detail) {}
    public record IconRowsParameters(List<IconRow> rows) {}
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record IconRows(String id, IconRowsParameters parameters, Presentation presentation) implements Node {
        public String item() { return "IconRows"; }
    }
    public record MatchScreenParameters(UUID candidateId, String requiredNativeState) {}
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record MatchScreen(String id, MatchScreenParameters parameters, List<? extends PresentationNode> components, Presentation presentation) implements Node {
        public String item() { return "MatchScreen"; }
    }
    public record Close(String label, Action action) {}
    public record MatchHeaderParameters(String brand, String variant, int width, Close close) {}
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record MatchHeader(String id, MatchHeaderParameters parameters, Presentation presentation) implements Node {
        public String item() { return "MatchHeader"; }
    }
    public record MatchPortraitsParameters(String currentPlayerLabel, String currentPlayerStatus, String candidateName,
                                          String candidateSportLabel, UUID candidatePhotoId) {}
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record MatchPortraits(String id, MatchPortraitsParameters parameters, Presentation presentation) implements Node {
        public String item() { return "MatchPortraits"; }
    }
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record MatchButton(String label, Action action, com.scout.backend.presentation.composition.Components.ButtonPresentation presentation) {}
    public record MatchActionsParameters(MatchButton primary) {}
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record MatchActions(String id, MatchActionsParameters parameters, Presentation presentation) implements Node {
        public String item() { return "MatchActions"; }
    }
    public record CardParameters(UUID candidateId, String requiredNativeState, boolean developmentProfile,
                                 Action passAction, Action likeAction) {}
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Card(String id, CardParameters parameters, List<? extends PresentationNode> components, Presentation presentation) implements Node {
        public String item() { return "SwipeCard"; }
    }
    public record Photo(UUID id, String accessibilityLabel) {}
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record GalleryParameters(List<Photo> photos, String distanceLabel) {}
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Gallery(String id, GalleryParameters parameters, List<Node> components, Presentation presentation) implements Node {
        public String item() { return "PhotoGallery"; }
    }
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record IdentityParameters(String name, int age, String introduction, String sportLabel, String levelLabel) {}
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Identity(String id, IdentityParameters parameters, Presentation presentation) implements Node {
        public String item() { return "ProfileIdentity"; }
    }
    public record Trait(String label, String descriptor, double value, String accent) {}
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record VibeParameters(String eyebrow, String title, String detail, String traitsHeading, String basis, List<Trait> traits) {}
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Vibe(String id, VibeParameters parameters, Presentation presentation) implements Node {
        public String item() { return "MatchVibe"; }
    }
    public record TextParameters(String text, String role) {}
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Text(String id, TextParameters parameters, Presentation presentation) implements Node {
        public String item() { return "Text"; }
    }
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record StackParameters(String spacing, String leadingIcon) {
        public StackParameters(String spacing) { this(spacing, null); }
    }
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Stack(String id, StackParameters parameters, List<? extends PresentationNode> components, Presentation presentation) implements Node {
        public String item() { return "Stack"; }
    }
}
