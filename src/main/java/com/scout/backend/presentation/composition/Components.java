package com.scout.backend.presentation.composition;

import com.scout.backend.presentation.registry.PresentationNode;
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
    public sealed interface Component extends PresentationNode permits Screen, Stack, Navigation, Introduction, Form, Field, Actions, Notice, Progress, Legal, OnboardingComponents.Screen, OnboardingComponents.Navigation, OnboardingComponents.Form, OnboardingComponents.Field, OnboardingComponents.Choice, OnboardingComponents.Photo, OnboardingComponents.Actions, OnboardingComponents.Text {
        String id();
        @JsonProperty("item") String item();
        @JsonProperty("version") default int version() { return 1; }
    }
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Screen(String id, ScreenParameters parameters, List<? extends PresentationNode> components, Presentation presentation) implements Component {
        public Screen(String id, ScreenParameters parameters, List<? extends PresentationNode> components) { this(id, parameters, components, null); }
        public Screen { components = List.copyOf(components); }
        public String item() { return "AuthScreen"; }
    }
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ScreenParameters(String screenId, NativeState requiredNativeState, AuthMessages messages) {
        public ScreenParameters(String screenId, NativeState requiredNativeState) { this(screenId, requiredNativeState, null); }
    }
    public enum NativeState { @JsonProperty("public") PUBLIC, @JsonProperty("sessionVerified") SESSION_VERIFIED, @JsonProperty("confirmationPending") CONFIRMATION_PENDING, @JsonProperty("resetRequested") RESET_REQUESTED, @JsonProperty("passwordRecovery") PASSWORD_RECOVERY, @JsonProperty("passwordUpdated") PASSWORD_UPDATED, @JsonProperty("recoveryExpired") RECOVERY_EXPIRED }
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Stack(String id, StackParameters parameters, List<? extends PresentationNode> components, Presentation presentation) implements Component {
        public Stack(String id, StackParameters parameters, List<? extends PresentationNode> components) { this(id, parameters, components, null); }
        public Stack { components = List.copyOf(components); }
        public String item() { return "AuthStack"; }
    }
    public record StackParameters(Spacing spacing) {}
    public enum Spacing { @JsonProperty("compact") COMPACT, @JsonProperty("regular") REGULAR }
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Navigation(String id, NavigationParameters parameters, Presentation presentation) implements Component {
        public Navigation(String id, NavigationParameters parameters) { this(id, parameters, null); }
        public String item() { return "AuthNavigation"; }
    }
    public record NavigationParameters(String brand, boolean back) {}
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Introduction(String id, IntroductionParameters parameters, Presentation presentation) implements Component {
        public Introduction(String id, IntroductionParameters parameters) { this(id, parameters, null); }
        public String item() { return "AuthIntroduction"; }
    }
    public record IntroductionParameters(String eyebrow, String title, String detail) {}
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Form(String id, FormParameters parameters, List<Component> components, Presentation presentation) implements Component {
        public Form(String id, FormParameters parameters, List<Component> components) { this(id, parameters, components, null); }
        public Form { components = List.copyOf(components); }
        public String item() { return "AuthForm"; }
    }
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record FormParameters(FormMode mode, Button secondary) {}
    public enum FormMode { @JsonProperty("signIn") SIGN_IN, @JsonProperty("signUp") SIGN_UP, @JsonProperty("passwordReset") PASSWORD_RESET, @JsonProperty("updatePassword") UPDATE_PASSWORD }
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Field(String id, FieldParameters parameters, Presentation presentation) implements Component {
        public Field(String id, FieldParameters parameters) { this(id, parameters, null); }
        public String item() { return "AuthField"; }
    }
    public record FieldParameters(FieldName field, String label, String placeholder, String helper) {}
    public enum FieldName { @JsonProperty("email") EMAIL, @JsonProperty("password") PASSWORD, @JsonProperty("passwordConfirmation") PASSWORD_CONFIRMATION }
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Actions(String id, ActionsParameters parameters, Presentation presentation) implements Component {
        public Actions(String id, ActionsParameters parameters) { this(id, parameters, null); }
        public String item() { return "AuthActions"; }
    }
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ActionsParameters(Button primary, Button secondary, Placement placement) {}
    public enum Placement { @JsonProperty("inline") INLINE, @JsonProperty("footer") FOOTER }
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Notice(String id, NoticeParameters parameters, Presentation presentation) implements Component {
        public Notice(String id, NoticeParameters parameters) { this(id, parameters, null); }
        public String item() { return "AuthNotice"; }
    }
    public record NoticeParameters(String title, String detail, Tone tone) {}
    public enum Tone { @JsonProperty("info") INFO, @JsonProperty("success") SUCCESS }
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Button(String label, Action action, ButtonPresentation presentation) {
        public Button(String label, Action action) { this(label, action, null); }
    }
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Progress(String id, ProgressParameters parameters, Presentation presentation) implements Component {
        public String item() { return "AuthProgress"; }
    }
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Legal(String id, LegalParameters parameters, Presentation presentation) implements Component {
        public Legal(String id, LegalParameters parameters) { this(id, parameters, null); }
        public String item() { return "AuthLegal"; }
    }
    public record LegalParameters(String detail, String termsLabel, String privacyLabel) {}
    public record ProgressParameters(String label, String accessibilityLabel, int current, int total) {}
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Presentation(Color foreground, Color secondaryForeground, Color accent, Color background,
                               Color border, Padding padding, Integer spacing, Alignment alignment) {}
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ButtonPresentation(Color foreground, Color background, Color backgroundEnd, Padding padding) {}
    public record Padding(int top, int trailing, int bottom, int leading) {
        public static Padding all(int value) { return new Padding(value, value, value, value); }
    }
    public enum Alignment {
        @JsonProperty("leading") LEADING, @JsonProperty("center") CENTER, @JsonProperty("trailing") TRAILING
    }
    public enum Color {
        @JsonProperty("text.primary") PRIMARY, @JsonProperty("text.secondary") SECONDARY,
        @JsonProperty("text.inverse") INVERSE, @JsonProperty("accent.mint") MINT,
        @JsonProperty("accent.cyan") CYAN, @JsonProperty("accent.blue") BLUE,
        @JsonProperty("surface.canvas") CANVAS, @JsonProperty("surface.glass") GLASS,
        @JsonProperty("surface.elevated") ELEVATED, @JsonProperty("surface.subtle") SUBTLE,
        @JsonProperty("border.glass") BORDER, @JsonProperty("clear") CLEAR
    }
    public sealed interface Action permits NativeAction, NavigateAction {
        @JsonProperty("kind") String kind();
    }
    public record NativeAction(Operation operation) implements Action { public String kind() { return "native"; } }
    public enum Operation { @JsonProperty("auth.signIn") SIGN_IN, @JsonProperty("auth.signUp") SIGN_UP, @JsonProperty("auth.resendConfirmation") RESEND_CONFIRMATION, @JsonProperty("auth.sendPasswordReset") SEND_PASSWORD_RESET, @JsonProperty("auth.updatePassword") UPDATE_PASSWORD }
    public record NavigateAction(Destination destination) implements Action { public String kind() { return "navigate"; } }
    public enum Destination {
        @JsonProperty("auth.login") LOGIN,
        @JsonProperty("auth.createAccount") CREATE_ACCOUNT,
        @JsonProperty("auth.forgotPassword") FORGOT_PASSWORD
    }
}
