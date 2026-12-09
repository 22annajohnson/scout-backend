package com.scout.backend.presentation.swipe;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.scout.backend.presentation.composition.Components.Presentation;
import com.scout.backend.presentation.composition.Components.Template;
import java.util.*;

/** Typed reusable nodes. Real profiles determine composition; fixtures are test-only. */
public final class SwipeComponents {
    private SwipeComponents() {}
    public record Document(int version, String requestId, Template template, List<Node> components) {}
    public sealed interface Node permits Card, Gallery, Identity, Vibe, Text, Stack {
        String id();
        @JsonProperty("item") String item();
        @JsonProperty("version") default int version() { return 1; }
    }
    public record Action(String kind, String operation) {}
    public record CardParameters(UUID candidateId, String requiredNativeState, boolean developmentProfile,
                                 Action passAction, Action likeAction) {}
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Card(String id, CardParameters parameters, List<Node> components, Presentation presentation) implements Node {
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
    public record StackParameters(String spacing) {}
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Stack(String id, StackParameters parameters, List<Node> components, Presentation presentation) implements Node {
        public String item() { return "Stack"; }
    }
}
