package com.scout.backend.presentation.composition;
import com.scout.backend.presentation.registry.PresentationNode;
import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;
import static com.scout.backend.presentation.composition.Components.*;
import com.scout.backend.domain.onboarding.OnboardingCommand.Action;

/** Authenticated profile presentation, deliberately separate from native credential fields. */
public final class OnboardingComponents {
    private OnboardingComponents() {}
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Screen(String id,ScreenParameters parameters,List<? extends PresentationNode> components,Presentation presentation) implements Component { public String item(){return "OnboardingScreen";} }
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ScreenParameters(String screenId,String requiredNativeState,Messages messages) {
        public ScreenParameters(String screenId,String requiredNativeState){this(screenId,requiredNativeState,null);}
    }
    public record Messages(String loading,String unavailableTitle,String unavailableDetail,String retry,String signOut,
            String alertTitle,String dismiss,String retryPhoto,String pendingPhoto,String saving,String uploading,
            String preparingPhoto,String locating,String basicsInvalid,String locationDenied,String photoInvalid,
            String deviceFailed,String uploadPending,String requestFailed) {}
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Navigation(String id,NavigationOptions parameters,Presentation presentation) implements Component { public String item(){return "OnboardingNavigation";} }
    public sealed interface NavigationOptions permits NavigationParameters,NavigationV2Parameters {}
    public record NavigationParameters(String brand,boolean back,String caption) implements NavigationOptions {}
    public enum BrandSize { compact,regular }
    public record NavigationV2Parameters(String brand,BrandSize brandSize,Trailing trailing) implements NavigationOptions {}
    public sealed interface Trailing permits Caption,BackButton {}
    public record Caption(String text) implements Trailing { @com.fasterxml.jackson.annotation.JsonProperty("kind") public String kind(){return "caption";} }
    public record BackButton(String accessibilityLabel,Submit action) implements Trailing {
        @com.fasterxml.jackson.annotation.JsonProperty("kind") public String kind(){return "button";}
        @com.fasterxml.jackson.annotation.JsonProperty("icon") public String icon(){return "back";}
    }
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Form(String id,FormParameters parameters,List<Component> components,Presentation presentation) implements Component { public String item(){return "ProfileForm";} }
    public record FormParameters(String mode) {}
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Field(String id,FieldParameters parameters,Presentation presentation) implements Component { public String item(){return "ProfileField";} }
    public record FieldParameters(String field,String label,String placeholder,String helper) {}
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Choice(String id,ChoiceParameters parameters,Presentation presentation) implements Component { public String item(){return "ChoiceCard";} }
    public record ChoiceParameters(String value,String title,String detail,String status,boolean selected,boolean available) {}
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Photo(String id,PhotoParameters parameters,Presentation presentation) implements Component { public String item(){return "PhotoStarter";} }
    public record PhotoParameters(String title,String detail,boolean available) {}
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Actions(String id,ActionsParameters parameters,Presentation presentation) implements Component { public String item(){return "OnboardingActions";} }
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ActionsParameters(Button primary,Button secondary,Placement placement) {}
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Button(String label,Intent action,ButtonPresentation presentation) { public Button(String label,Intent action){this(label,action,null);} }
    public sealed interface Intent permits Submit,Native {}
    public record Submit(Action operation) implements Intent { public String kind(){return "submit";} @com.fasterxml.jackson.annotation.JsonProperty("kind") public String type(){return kind();} }
    public enum NativeOperation { @com.fasterxml.jackson.annotation.JsonProperty("auth.signOut") SIGN_OUT, @com.fasterxml.jackson.annotation.JsonProperty("onboarding.useLocation") LOCATION, @com.fasterxml.jackson.annotation.JsonProperty("onboarding.choosePhoto") PHOTO }
    public record Native(NativeOperation operation) implements Intent { @com.fasterxml.jackson.annotation.JsonProperty("kind") public String kind(){return "native";} }
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Text(String id,TextParameters parameters,Presentation presentation) implements Component { public String item(){return "Text";} }
    public record TextParameters(String text,String role) {}
}
