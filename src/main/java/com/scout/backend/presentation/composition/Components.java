package com.scout.backend.presentation.composition;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;

/** Closed presentation vocabulary: no arbitrary parameter maps, bindings, URLs or credential values. */
public final class Components {
    private Components() {}
    public record Document(int version, String requestId, Template template, List<Component> components) {
        public Document { components = List.copyOf(components); }
    }
    public record Template(String id, int revision) {}
    public sealed interface Component permits Screen, Stack, Navigation, Introduction, Form, Field, Actions, Notice {
        String id();
        @JsonProperty("item") String item();
        @JsonProperty("version") default int version() { return 1; }
    }
    public record Screen(String id, ScreenParameters parameters, List<Component> components) implements Component {
        public Screen { components = List.copyOf(components); }
        public String item() { return "AuthScreen"; }
    }
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ScreenParameters(String screenId, NativeState requiredNativeState) {}
    public enum NativeState { @JsonProperty("public") PUBLIC, @JsonProperty("sessionVerified") SESSION_VERIFIED }
    public record Stack(String id, StackParameters parameters, List<Component> components) implements Component {
        public Stack { components = List.copyOf(components); }
        public String item() { return "AuthStack"; }
    }
    public record StackParameters(Spacing spacing) {}
    public enum Spacing { @JsonProperty("compact") COMPACT, @JsonProperty("regular") REGULAR }
    public record Navigation(String id, NavigationParameters parameters) implements Component {
        public String item() { return "AuthNavigation"; }
    }
    public record NavigationParameters(String brand, boolean back) {}
    public record Introduction(String id, IntroductionParameters parameters) implements Component {
        public String item() { return "AuthIntroduction"; }
    }
    public record IntroductionParameters(String eyebrow, String title, String detail) {}
    public record Form(String id, FormParameters parameters, List<Component> components) implements Component {
        public Form { components = List.copyOf(components); }
        public String item() { return "AuthForm"; }
    }
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record FormParameters(FormMode mode, Button secondary) {}
    public enum FormMode { @JsonProperty("signIn") SIGN_IN }
    public record Field(String id, FieldParameters parameters) implements Component {
        public String item() { return "AuthField"; }
    }
    public record FieldParameters(FieldName field, String label, String placeholder, String helper) {}
    public enum FieldName { @JsonProperty("email") EMAIL, @JsonProperty("password") PASSWORD }
    public record Actions(String id, ActionsParameters parameters) implements Component {
        public String item() { return "AuthActions"; }
    }
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ActionsParameters(Button primary, Button secondary, Placement placement) {}
    public enum Placement { @JsonProperty("inline") INLINE, @JsonProperty("footer") FOOTER }
    public record Notice(String id, NoticeParameters parameters) implements Component {
        public String item() { return "AuthNotice"; }
    }
    public record NoticeParameters(String title, String detail, Tone tone) {}
    public enum Tone { @JsonProperty("info") INFO, @JsonProperty("success") SUCCESS }
    public record Button(String label, Action action) {}
    public sealed interface Action permits NativeAction, NavigateAction {
        @JsonProperty("kind") String kind();
    }
    public record NativeAction(Operation operation) implements Action { public String kind() { return "native"; } }
    public enum Operation { @JsonProperty("auth.signIn") SIGN_IN }
    public record NavigateAction(Destination destination) implements Action { public String kind() { return "navigate"; } }
    public enum Destination {
        @JsonProperty("auth.createAccount") CREATE_ACCOUNT,
        @JsonProperty("auth.forgotPassword") FORGOT_PASSWORD
    }
}
