package com.scout.backend.presentation.profile;

import com.scout.backend.domain.profile.*;
import com.scout.backend.presentation.registry.PresentationNode;
import com.scout.backend.presentation.composition.Components.Template;
import com.scout.backend.presentation.swipe.SwipeComponents;
import java.util.*;
import static com.scout.backend.presentation.profile.ProfileComponents.*;

/** Typed compositions are built from saved state, not JSON fixture templates. */
public final class ProfileComposer {
    public record DayDocument(int day,Document screen) {}
    public record Screens(Document overview,Document basics,Document photosBio,Document game,Document location,Document availability,List<DayDocument> days) {}
    public record Messages(String loading,String loadFailed,String saveFailed,String saved,String publishFailed,String published,
        String invalidInput,String invalidRange,String tooManyRanges,String invalidTimeZone,String conflict,String retry,
        String locationDenied,String photoInvalid,String photoUploadFailed,String photoLimit,String profileRequired,
        String discardTitle,String discardDetail,String discard,String keepEditing,String entryLabel,String saving,String publishing) {}
    public Messages messages(){return new Messages("Loading your profile…","Your profile could not be loaded. Try again.","Your changes could not be saved. Try again.","Draft saved.","Your profile could not be published. Try again.","Your profile is ready to play.","Check the highlighted fields.","Choose a later end time, or select next day for overnight availability.","Use no more than eight time ranges per day.","Choose a valid time zone.","Your profile changed elsewhere. Reload before saving again.","Try again","Allow location access in Settings, or try again later.","Choose a photo that can be opened and is smaller than 20 MB.","Your photo could not be saved. Try again.","You can add up to three photos.","Complete and publish your profile before passing or liking players.","Leave unsaved changes?","Your last saved draft will be kept.","Leave","Keep editing","Build your profile","Saving your draft…","Publishing your profile…");}
    private BoundNode bound(String id,Parameters params){return new BoundNode(id,params);}
    private PresentationNode text(String id,String value,String role){return new SwipeComponents.Text(id,new SwipeComponents.TextParameters(value,role),null);}
    private Button button(String label,String style,Action action){return new Button(label,style,action);}
    private BoundNode save(String section){return bound("save",new Actions(List.of(button("Save changes","primary",Action.section("saveSection",section)))));}
    private Document doc(String section,String request,List<PresentationNode> body) {
        var nodes=new ArrayList<PresentationNode>();nodes.add(bound("navigation",new Navigation("SCOUT",section.equals("overview") ? "Close profile" : "Back",Action.nativeAction(section.equals("overview") ? "close" : "back"))));nodes.addAll(body);
        return new Document(1,request,new Template("profile."+section,1),List.of(new Screen("profile",new ScreenParameters(section,"sessionVerified"),List.copyOf(nodes),null)));
    }
    public Screens screens(ProfileDraft state,String request) {
        var overview=new ArrayList<PresentationNode>();
        overview.add(bound("completion",new Completion("Your player card starts here.",state.completedEssentials()+" of 3 essentials complete","Your draft stays private until you save your profile.",state.completedEssentials(),3)));
        for(var pair:List.of(new String[]{"basics","Your basics","Name, age and sport"},new String[]{"photosBio","Photos + bio","Help players get to know you"},new String[]{"game","Your game","Experience and play preferences"},new String[]{"location","Where you play","Location and search radius"},new String[]{"availability","Availability","Find a time that works"}))
            overview.add(bound("section."+pair[0],new SectionRow(pair[1],pair[2],Action.section("editSection",pair[0]))));
        var disclosure = text("availability.disclosure",
            "Players who see your card can see all your published play times for the next seven days, even when your schedules don’t overlap.", "body");
        overview.add(disclosure);
        overview.add(bound("publish",new Actions(List.of(button("Save my profile","primary",Action.publish())))));
        var basics=List.<PresentationNode>of(text("title","Your basics","headline"),bound("name",new TextInput("firstName","First name","Your first name","",false)),bound("age",new TextInput("age","Age","Your age","Scout is for players aged 18 and over.",false)),bound("sport",new ChoiceGroup("sportId","Sport","Pickleball is available now.",false,List.of(new Option("pickleball","Pickleball","")))),save("basics"));
        var photos=List.<PresentationNode>of(text("title","Photos + bio","headline"),bound("photos",new PhotoManager("photos","Show your player side","Add one to three photos. Your first photo leads your card.",button("Add photo","secondary",Action.nativeAction("choosePhoto")),button("Replace","text",Action.nativeAction("replacePhoto")),button("Remove","text",Action.nativeAction("removePhoto")),button("Make main photo","text",Action.nativeAction("makeMain")),"Main photo","Extra photo","Add a photo")),bound("bio",new TextInput("bio","About you","A little about how you like to play","Keep it under 200 characters.",true)),save("photosBio"));
        var game=List.<PresentationNode>of(text("title","Your game","headline"),bound("skill",new ChoiceGroup("skill","How is your game?","Choose the level that feels right today.",false,List.of(new Option("justStarting","Just starting","Learning the basics"),new Option("gettingComfortable","Getting comfortable","Building consistency"),new Option("confident","Confident","Comfortable on court")))),bound("intensity",new ChoiceGroup("intensity","Your kind of game","",false,List.of(new Option("goodCompany","Good company","Friendly games and good people"),new Option("challenge","A challenge","Push your game further")))),bound("intents",new ChoiceGroup("intents","What are you looking for?","Choose all that fit.",true,List.of(new Option("regularPartner","A regular partner",""),new Option("pickupGames","Pickup games",""),new Option("learnTogether","Learn together",""),new Option("tournaments","Tournaments","")))),save("game"));
        var location=List.<PresentationNode>of(text("title","Where you play","headline"),bound("location",new Location("location","Find players nearby","Tap Use my location to update your area. Tap Save changes, then Save my profile to refresh your deck. Only your approximate location is saved.","Search radius",1,62,button("Use my location","secondary",Action.nativeAction("useLocation")),"mi")),save("location"));
        var weekly=new ArrayList<PresentationNode>();weekly.add(text("title","When do you like to play?","headline"));weekly.add(disclosure);weekly.add(bound("timeZone",new ProfileComponents.TimeZone("Time zone","Your weekly times use this time zone.",Action.nativeAction("chooseTimeZone"),"Search time zones","Use time zone","Cancel")));
        String[] labels={"Monday","Tuesday","Wednesday","Thursday","Friday","Saturday","Sunday"};var days=new ArrayList<DayDocument>();
        for(int day=1;day<=7;day++) {
            weekly.add(bound("day."+day,new DayRow(new Binding(day),labels[day-1],"Not available","Add times","Edit times",Action.day("editDay",day))));
            days.add(new DayDocument(day,doc("availability",request,List.of(text("title",labels[day-1],"headline"),bound("rangeBar",new RangeBar(List.of("12 AM","6 AM","12 PM","6 PM","12 AM"),"Available times",new Binding(day))),bound("ranges",new RangeEditor(new Binding(day),"From","To","Ends next day","No times added",button("Add time","secondary",Action.day("addRange",day)),button("Remove time","text",Action.day("removeRange",day)))),bound("apply",new Actions(List.of(button("Save times","primary",Action.day("applyDay",day)),button("Back","text",Action.nativeAction("back")))))))));
        }
        weekly.add(save("availability"));
        return new Screens(doc("overview",request,overview),doc("basics",request,basics),doc("photosBio",request,photos),doc("game",request,game),doc("location",request,location),doc("availability",request,weekly),List.copyOf(days));
    }
}
