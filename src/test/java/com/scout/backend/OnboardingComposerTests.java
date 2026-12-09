package com.scout.backend;

import com.scout.backend.domain.onboarding.*;
import com.scout.backend.presentation.onboarding.OnboardingContract;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import java.nio.file.*;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class OnboardingComposerTests {
    final OnboardingContract contract=new OnboardingContract();
    final ObjectMapper json=new ObjectMapper();
    final UUID user=UUID.fromString("11111111-1111-4111-8111-111111111111");
    OnboardingComposerTests() throws Exception {}
    OnboardingCommand command(OnboardingState state,OnboardingCommand.Action action,String name,Integer age,String sport) {
        return new OnboardingCommand(UUID.randomUUID(),state.revision(),action,name,age,sport,null,null,null);
    }
    @Test void allStepsComposeFromPersistedStateAndBackPreservesValues() {
        var state=OnboardingState.fresh(user);validate(state);
        state=OnboardingTransitions.apply(state,command(state,OnboardingCommand.Action.start,null,null,null));validate(state);
        state=OnboardingTransitions.apply(state,command(state,OnboardingCommand.Action.saveBasics,"  Zoë  ",18,null));validate(state);
        assertThat(state.firstName()).isEqualTo("Zoë");
        state=OnboardingTransitions.apply(state,command(state,OnboardingCommand.Action.back,null,null,null));validate(state);
        assertThat(state.firstName()).isEqualTo("Zoë");assertThat(state.reachedStep()).isEqualTo(2);
        state=OnboardingTransitions.apply(state,command(state,OnboardingCommand.Action.saveBasics,"Zoë",18,null));
        state=OnboardingTransitions.apply(state,command(state,OnboardingCommand.Action.skipLocation,null,null,null));validate(state);
        state=OnboardingTransitions.apply(state,command(state,OnboardingCommand.Action.saveSport,null,null,"pickleball"));validate(state);
        state=OnboardingTransitions.apply(state,command(state,OnboardingCommand.Action.skipPhoto,null,null,null));validate(state);
        assertThat(state.completed()).isTrue();
        var completed=state;
        assertThatThrownBy(()->OnboardingTransitions.apply(completed,command(completed,OnboardingCommand.Action.back,null,null,null))).hasMessage("already_completed");
    }
    @Test void invalidInputAndForwardSkippingFailWithoutMutatingState() {
        var fresh=OnboardingState.fresh(user);
        assertThatThrownBy(()->OnboardingTransitions.apply(fresh,command(fresh,OnboardingCommand.Action.skipPhoto,null,null,null))).hasMessage("invalid_transition");
        var basics=OnboardingTransitions.apply(fresh,command(fresh,OnboardingCommand.Action.start,null,null,null));
        for(int age:new int[]{17,151}) assertThatThrownBy(()->OnboardingTransitions.apply(basics,command(basics,OnboardingCommand.Action.saveBasics,"A",age,null))).hasMessage("invalid_input");
        for(String name:List.of(" ","x".repeat(81),"name\nvalue")) assertThatThrownBy(()->OnboardingTransitions.apply(basics,command(basics,OnboardingCommand.Action.saveBasics,name,18,null))).hasMessage("invalid_input");
        assertThat(fresh.revision()).isZero();
        assertThatThrownBy(()->OnboardingTransitions.apply(basics,command(fresh,OnboardingCommand.Action.start,null,null,null))).hasMessage("revision_conflict");
    }
    @Test void locationIsRoundedAndOptionalStatesDrivePhotoComposition() throws Exception {
        var state=new OnboardingState(user,2,2,2,"A",18,null,false,"unset",null,null,"unset",null);
        var next=OnboardingTransitions.apply(state,new OnboardingCommand(UUID.randomUUID(),2,OnboardingCommand.Action.saveLocation,null,null,null,40.123456,-73.987654,null));
        assertThat(next.latitude()).isEqualTo(40.12);assertThat(next.longitude()).isEqualTo(-73.99);
        for(String status:List.of("unset","saved","skipped")) {
            var photo=new OnboardingState(user,4,4,4,"A",18,"pickleball",false,"saved",40.12,-73.99,status,status.equals("saved")?UUID.randomUUID():null);
            String wire=contract.response(contract.state(photo,"test"));
            assertThat(wire).contains(status.equals("saved")?"savePhoto":"onboarding.choosePhoto");
        }
    }
    @Test void sharedBasicsExampleAndGateNegativeRemainSmallAndIndependent() throws Exception {
        var state=new OnboardingState(user,1,1,1,null,null,null,false,"unset",null,null,"unset",null);
        var actual=json.readTree(contract.response(contract.state(state,"fixture-onboarding-v1")));
        var path=Path.of("contracts/onboarding-v1/fixtures/basics.json");
        if(Boolean.getBoolean("updateFixtures")){Files.createDirectories(path.getParent());Files.writeString(path,json.writerWithDefaultPrettyPrinter().writeValueAsString(actual)+"\n");}
        assertThat(actual).isEqualTo(json.readTree(Files.readString(path)));
        var invalid=actual.deepCopy();
        ((com.fasterxml.jackson.databind.node.ObjectNode)invalid.at("/result/screen/components/0/parameters")).put("requiredNativeState","public");
        assertThatThrownBy(()->contract.validateResponse(invalid)).hasMessage("Invalid onboarding response");
    }
    @Test void choiceAndSavedPhotoExamplesCoverDistinctNewNodes() throws Exception {
        for(int step: new int[]{3,4}) {
            var state=new OnboardingState(user,step+1,step,step,"Alex",25,step==4?"pickleball":null,false,"saved",40.12,-73.99,step==4?"saved":"unset",step==4?UUID.fromString("22222222-2222-4222-8222-222222222222"):null);
            var actual=json.readTree(contract.response(contract.state(state,"fixture-onboarding-v1")));
            var path=Path.of("contracts/onboarding-v1/fixtures/"+(step==3?"sport-choice":"saved-photo")+".json");
            if(Boolean.getBoolean("updateFixtures"))Files.writeString(path,json.writerWithDefaultPrettyPrinter().writeValueAsString(actual)+"\n");
            assertThat(actual).isEqualTo(json.readTree(Files.readString(path)));
        }
    }
    @Test void semanticTreeLimitsMatchNativeDecoder() throws Exception {
        var base=json.readTree(Files.readString(Path.of("contracts/onboarding-v1/fixtures/basics.json")));
        contract.validateResponse(base);
        var progress=base.deepCopy();
        ((com.fasterxml.jackson.databind.node.ObjectNode)progress.at("/result/screen/components/0/components/1/parameters")).put("current",5);
        assertThatThrownBy(()->contract.validateResponse(progress)).hasMessage("Invalid onboarding progress");
        var deep=base.deepCopy();var root=(com.fasterxml.jackson.databind.node.ObjectNode)deep.at("/result/screen/components/0");
        var leaf=json.createObjectNode();leaf.put("id","leaf").put("item","Text").put("version",1);leaf.putObject("parameters").put("text","Test").put("role","body");
        com.fasterxml.jackson.databind.JsonNode nested=leaf;
        for(int level=0;level<4;level++){var stack=json.createObjectNode();stack.put("id","stack"+level).put("item","AuthStack").put("version",1);stack.putObject("parameters").put("spacing","regular");stack.putArray("components").add(nested);nested=stack;}
        root.putArray("components").add(nested);contract.validateResponse(deep); // root + four stacks + leaf = six
        var outer=json.createObjectNode();outer.put("id","outer").put("item","AuthStack").put("version",1);outer.putObject("parameters").put("spacing","regular");outer.putArray("components").add(nested);root.putArray("components").add(outer);
        assertThatThrownBy(()->contract.validateResponse(deep)).hasMessage("Invalid onboarding tree");
        var wide=base.deepCopy();var children=((com.fasterxml.jackson.databind.node.ObjectNode)wide.at("/result/screen/components/0")).putArray("components");
        for(int group=0;group<9;group++){var stack=json.createObjectNode();stack.put("id","group"+group).put("item","AuthStack").put("version",1);stack.putObject("parameters").put("spacing","regular");var leaves=stack.putArray("components");for(int i=0;i<11;i++){var copy=leaf.deepCopy();copy.put("id","leaf"+group+"_"+i);leaves.add(copy);}children.add(stack);}
        assertThatThrownBy(()->contract.validateResponse(wide)).hasMessage("Invalid onboarding tree");
    }
    @Test void unknownFieldsAndCredentialPayloadsAreRejected() {
        String valid="{\"idempotencyKey\":\"11111111-1111-4111-8111-111111111111\",\"expectedRevision\":0,\"action\":\"start\",\"values\":{}}";
        assertThat(contract.command(valid).action()).isEqualTo(OnboardingCommand.Action.start);
        for(String extra:List.of("userId","password","accessToken")) {
            String invalid=valid.replace("\"values\":{}","\"values\":{\""+extra+"\":\"forbidden\"}");
            assertThatThrownBy(()->contract.command(invalid)).hasMessage("invalid_input");
        }
    }
    private void validate(OnboardingState state){contract.response(contract.state(state,"test"));}
}
