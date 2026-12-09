package com.scout.backend.presentation.composition;

import com.scout.backend.domain.onboarding.OnboardingState;
import com.scout.backend.domain.onboarding.OnboardingCommand.Action;
import java.util.ArrayList;
import java.util.List;
import static com.scout.backend.presentation.composition.Components.*;
import static com.scout.backend.presentation.composition.OnboardingComponents.NativeOperation.*;

/** Production trees are assembled from verified persisted state, never static JSON. */
public final class OnboardingComposer {
    private static final Presentation ROOT=new Presentation(null,null,null,Color.CANVAS,null,Padding.all(24),20,Alignment.LEADING);
    private static final Presentation PANEL=new Presentation(null,null,null,Color.ELEVATED,Color.BORDER,Padding.all(20),16,Alignment.LEADING);
    private static final Presentation CHOICE=new Presentation(null,null,null,null,null,Padding.all(20),8,Alignment.LEADING);
    private static final Presentation FOOTER=new Presentation(null,null,null,null,null,null,8,Alignment.CENTER);
    private static final Presentation CYAN=new Presentation(Color.CYAN,null,null,null,null,null,null,null);
    public Document compose(OnboardingState state,String requestId) { return compose(state,requestId,false); }
    public Document compose(OnboardingState state,String requestId,boolean feedback) {
        var nodes=new ArrayList<Component>(); int step=state.currentStep();
        nodes.add(new OnboardingComponents.Navigation("onboarding.navigation",feedback ? new OnboardingComponents.NavigationV2Parameters("SCOUT",OnboardingComponents.BrandSize.compact,
            step>0 && step<5 ? new OnboardingComponents.BackButton("Back",new OnboardingComponents.Submit(Action.back)) : new OnboardingComponents.Caption("LET’S PLAY"))
            : new OnboardingComponents.NavigationParameters("SCOUT",step>0 && step<5,step==0 || step==5?"LET’S PLAY":""),null));
        if(step>0 && step<5) nodes.add(new Progress("onboarding.progress",new ProgressParameters("QUICK SETUP  /  "+step+" OF 4","Step "+step+" of 4",step,4),null));
        String title,detail;
        switch(step) {
            case 0 -> {title="A little setup.\nA lot more play.";detail="Just the basics to get you in. Build your full swipe card later.";}
            case 1 -> {title="What should\nwe call you?";detail="A name and age. That’s your starting lineup.";}
            case 2 -> {title="Good games.\nCloser to you.";detail="Save your approximate area for future nearby-player features.";}
            case 3 -> {title="What are\nwe playing?";detail="One sport to start. There’s more on the way.";}
            case 4 -> {title="Put a face\nto your game.";detail="Start with one photo. Your full highlight reel can come later.";}
            default -> {title="You’re in.";detail="Your starter profile is saved. Discovery and full profile editing are coming later.";}
        }
        nodes.add(new Introduction("onboarding.introduction",new IntroductionParameters(step==0?"YOUR NEXT GOOD GAME STARTS HERE":step==5?"YOU’RE ON THE ROSTER":"",title,detail)));
        switch(step) {
            case 0 -> {
                nodes.add(new Stack("onboarding.preview",new StackParameters(Spacing.REGULAR),List.of(text("preview.title","A few basics. Then you’re free.","headline"),text("preview.name","01   Your name & age","body"),text("preview.area","02   Your area","body"),text("preview.sport","03   Your sport","body"),text("preview.photo","04   A photo, if you’re ready","body")),PANEL));
                nodes.add(later());nodes.add(actions("Let’s get you in",new OnboardingComponents.Submit(Action.start),null,null));
            }
            case 1 -> {
                nodes.add(new OnboardingComponents.Form("onboarding.basics",new OnboardingComponents.FormParameters("basics"),List.of(
                    new OnboardingComponents.Field("onboarding.firstName",new OnboardingComponents.FieldParameters("firstName","First name","Your first name","The name other players will see."),null),
                    new OnboardingComponents.Field("onboarding.age",new OnboardingComponents.FieldParameters("age","Age","18 or older","Shown on your starter card."),null)),PANEL));
                nodes.add(text("basics.note","Keep it simple. Your bio and playing style come later.","caption"));
                nodes.add(actions("Next up",new OnboardingComponents.Submit(Action.saveBasics),"Back",new OnboardingComponents.Submit(Action.back)));
            }
            case 2 -> {
                nodes.add(new Notice("onboarding.location",new NoticeParameters(state.locationStatus().equals("saved")?"Your approximate area is saved.":"Find your local lineup.","Only an approximate area is saved. Your exact location won’t appear on your card.",Tone.INFO),PANEL));
                nodes.add(text("location.note","You’re in control. You can skip this step.","caption"));
                nodes.add(later());nodes.add(actions("Use my location",new OnboardingComponents.Native(LOCATION),"Not now",new OnboardingComponents.Submit(Action.skipLocation)));
            }
            case 3 -> {
                nodes.add(new OnboardingComponents.Choice("onboarding.pickleball",new OnboardingComponents.ChoiceParameters("pickleball","Pickleball","Start here. Find your next good game.","SELECTED ✓",true,true),CHOICE));
                nodes.add(new OnboardingComponents.Choice("onboarding.tennis",new OnboardingComponents.ChoiceParameters("tennis","Tennis","Next up. We’ll keep you posted.","COMING SOON",false,false),CHOICE));
                nodes.add(text("sport.note","We’re starting with pickleball. Your profile can grow with your game.","caption"));
                nodes.add(actions("That’s my game",new OnboardingComponents.Submit(Action.saveSport),"Back",new OnboardingComponents.Submit(Action.back)));
            }
            case 4 -> {
                nodes.add(new OnboardingComponents.Photo("onboarding.photo",new OnboardingComponents.PhotoParameters("A face to the name.","One photo is plenty to start. Or skip it for now.",true),PANEL));
                nodes.add(text("photo.note","Your photo is saved privately with your starter profile.","caption"));
                nodes.add(actions(state.photoId()==null?"Add a photo":"Continue",state.photoId()==null?new OnboardingComponents.Native(PHOTO):new OnboardingComponents.Submit(Action.savePhoto),"Skip for now",new OnboardingComponents.Submit(Action.skipPhoto)));
            }
            default -> {
                nodes.add(new Stack("onboarding.summary",new StackParameters(Spacing.REGULAR),List.of(text("summary.name",state.firstName()+", "+state.age(),"headline"),new OnboardingComponents.Text("onboarding.summary.sport",new OnboardingComponents.TextParameters("PICKLEBALL · STARTER PROFILE","label"),CYAN),text("summary.detail","The essentials are in. The rest is yours to add.","body")),PANEL));
                nodes.add(actions("Sign out",new OnboardingComponents.Native(SIGN_OUT),null,null));
            }
        }
        return new Document(1,requestId,new Template("onboarding_"+state.stepName(),1),List.of(new OnboardingComponents.Screen("onboarding.screen",new OnboardingComponents.ScreenParameters(state.stepName(),"sessionVerified",feedback?messages():null),nodes,ROOT)));
    }
    private OnboardingComponents.Messages messages() {
        return new OnboardingComponents.Messages("Getting your setup ready","Your setup is unavailable",
            "Your progress will appear here once it is loaded.","Try again","Sign out","Scout","OK","Retry photo",
            "Photo not saved","Saving your progress","Uploading your photo","Preparing your photo",
            "Finding your approximate area","Enter your first name and an age between 18 and 150.",
            "Location is unavailable. You can allow access in Settings or skip this step.",
            "Choose a photo that can be opened, or try a smaller image.","That didn’t work. Please try again, or skip this optional step.",
            "Finish uploading your photo before continuing.","Your setup could not be saved. Please try again.");
    }
    private Component text(String id,String text,String role){return new OnboardingComponents.Text("onboarding."+id,new OnboardingComponents.TextParameters(text,role),null);}
    private Component later(){return new Notice("onboarding.later",new NoticeParameters("Your full card can wait.","Bio, level, availability and more photos will come later.",Tone.INFO),PANEL);}
    private Component actions(String label,OnboardingComponents.Intent intent,String secondary,OnboardingComponents.Intent other){return new OnboardingComponents.Actions("onboarding.actions",new OnboardingComponents.ActionsParameters(new OnboardingComponents.Button(label,intent),secondary==null?null:new OnboardingComponents.Button(secondary,other,new ButtonPresentation(Color.SECONDARY,null,null,null)),Placement.FOOTER),FOOTER);}
}
