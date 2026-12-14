package com.scout.backend.presentation.profile;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.scout.backend.presentation.registry.PresentationNode;
import com.scout.backend.presentation.composition.Components.*;
import java.util.List;

/** Closed bound-input vocabulary. Portable body nodes remain owned by the common registry. */
public final class ProfileComponents {
    private ProfileComponents() {}
    public record Document(int version,String requestId,Template template,List<Screen> components) {}
    public record ScreenParameters(String section,String requiredNativeState) {}
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Screen(String id,ScreenParameters parameters,List<PresentationNode> components,Presentation presentation) implements PresentationNode {
        public String item(){return "ProfileScreen";}
    }
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Action(String kind,String operation,String section,Integer day) {
        public static Action nativeAction(String operation){return new Action("native","profile."+operation,null,null);}
        public static Action section(String operation,String section){return new Action(operation.equals("saveSection")?"submit":"native","profile."+operation,section,null);}
        public static Action day(String operation,int day){return new Action("native","profile."+operation,null,day);}
        public static Action publish(){return new Action("submit","profile.publish",null,null);}
    }
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Button(String label,String style,Action action,ButtonPresentation presentation) {
        public Button(String label,String style,Action action){this(label,style,action,null);}
    }
    public sealed interface Parameters permits Navigation,Completion,SectionRow,TextInput,PhotoManager,ChoiceGroup,Location,DayRow,TimeZone,RangeBar,RangeEditor,Actions {}
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record BoundNode(String id,Parameters parameters,Presentation presentation) implements PresentationNode {
        public String item(){return switch(parameters) {
            case Navigation ignored->"ProfileNavigation";case Completion ignored->"ProfileCompletion";
            case SectionRow ignored->"ProfileSectionRow";case TextInput ignored->"ProfileTextInput";
            case PhotoManager ignored->"ProfilePhotoManager";case ChoiceGroup ignored->"ProfileChoiceGroup";
            case Location ignored->"ProfileLocation";case DayRow ignored->"AvailabilityDayRow";
            case TimeZone ignored->"AvailabilityTimeZone";case RangeBar ignored->"AvailabilityRangeBar";
            case RangeEditor ignored->"AvailabilityRangeEditor";case Actions ignored->"ProfileActions";};}
        public BoundNode(String id,Parameters parameters){this(id,parameters,null);}
    }
    public record Navigation(String brand,String closeLabel,Action action) implements Parameters {}
    public record Completion(String title,String summary,String detail,int current,int total) implements Parameters {}
    public record SectionRow(String title,String detail,Action action) implements Parameters {}
    public record TextInput(String binding,String label,String placeholder,String helper,boolean multiline) implements Parameters {}
    public record PhotoManager(String binding,String title,String helper,Button choose,Button replace,Button remove,Button makeMain,
            String mainLabel,String extraLabel,String emptyLabel) implements Parameters {}
    public record Option(String id,String label,String detail) {}
    public record ChoiceGroup(String binding,String title,String helper,boolean multiple,List<Option> options) implements Parameters {}
    public record Location(String binding,String title,String helper,String radiusLabel,int minimumMiles,int maximumMiles,Button useLocation,String unitLabel) implements Parameters {}
    public record Binding(String kind,int day){public Binding(int day){this("draftDay",day);}}
    public record DayRow(Binding binding,String label,String emptySummary,String addLabel,String editLabel,Action action) implements Parameters {}
    public record TimeZone(String label,String helper,Action action,String searchLabel,String confirmLabel,String cancelLabel) implements Parameters {}
    public record RangeBar(List<String> scaleLabels,String accessibilityLabel,Binding binding) implements Parameters {}
    public record RangeEditor(Binding binding,String fromLabel,String toLabel,String nextDayLabel,String emptyLabel,Button add,Button remove) implements Parameters {}
    public record Actions(List<Button> buttons) implements Parameters {}
}
