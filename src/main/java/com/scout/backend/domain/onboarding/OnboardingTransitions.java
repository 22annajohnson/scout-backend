package com.scout.backend.domain.onboarding;

import java.util.LinkedHashMap;

/** Pure business transitions. Client navigation never authorizes a later step. */
public final class OnboardingTransitions {
    private OnboardingTransitions() {}
    public static OnboardingState apply(OnboardingState state, OnboardingCommand command) {
        if (state.revision()!=command.expectedRevision()) throw new OnboardingFailure("revision_conflict");
        if (state.completed()) throw new OnboardingFailure("already_completed");
        int step=state.currentStep();
        String name=state.firstName(), sport=state.sportId(); Integer age=state.age();
        String locationStatus=state.locationStatus(),photoStatus=state.photoStatus(); Double latitude=state.latitude(),longitude=state.longitude(); java.util.UUID photoId=state.photoId();
        switch(command.action()) {
            case start -> { require(step==0); step=1; }
            case saveBasics -> {
                require(step==1);
                name=command.firstName()==null ? "" : command.firstName().strip(); age=command.age();
                var errors=new LinkedHashMap<String,String>();
                if (name.isEmpty() || name.codePointCount(0,name.length())>80 || name.codePoints().anyMatch(Character::isISOControl))
                    errors.put("firstName", "Enter a name between 1 and 80 characters.");
                if (age==null || age<18 || age>150) errors.put("age", "Enter an age between 18 and 150.");
                if (!errors.isEmpty()) throw new OnboardingFailure("invalid_input",errors);
                step=2;
            }
            case saveLocation -> {
                require(step==2); latitude=command.latitude();longitude=command.longitude();
                if(latitude==null || longitude==null || !Double.isFinite(latitude) || !Double.isFinite(longitude) || Math.abs(latitude)>90 || Math.abs(longitude)>180)
                    throw new OnboardingFailure("invalid_input",java.util.Map.of("location","Choose a valid approximate location."));
                latitude=Math.round(latitude*100.0)/100.0;longitude=Math.round(longitude*100.0)/100.0;locationStatus="saved";step=3;
            }
            case skipLocation -> { require(step==2); latitude=null;longitude=null;locationStatus="skipped";step=3; }
            case saveSport -> { require(step==3); if (!"pickleball".equals(command.sportId())) throw new OnboardingFailure("invalid_input",java.util.Map.of("sportId","Choose Pickleball to continue.")); sport="pickleball"; step=4; }
            case savePhoto -> { require(step==4 && name!=null && age!=null && sport!=null); if(command.photoId()==null) throw new OnboardingFailure("invalid_input"); photoId=command.photoId();photoStatus="saved";step=5; }
            case skipPhoto -> { require(step==4 && name!=null && age!=null && sport!=null);photoId=null;photoStatus="skipped";step=5; }
            case back -> { require(step>0); step--; }
        }
        return new OnboardingState(state.userId(),state.revision()+1,step,Math.max(step,state.reachedStep()),name,age,sport,step==5,locationStatus,latitude,longitude,photoStatus,photoId);
    }
    private static void require(boolean condition) { if (!condition) throw new OnboardingFailure("invalid_transition"); }
}
