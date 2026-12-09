package com.scout.backend;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.scout.backend.domain.onboarding.OnboardingState;
import com.scout.backend.presentation.onboarding.OnboardingContract;
import java.nio.file.*;
import java.util.*;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class OnboardingFeedbackTests {
    final OnboardingContract contract=new OnboardingContract();
    final ObjectMapper json=new ObjectMapper();
    final UUID user=UUID.fromString("11111111-1111-4111-8111-111111111111");
    static final String ROOT="/result/screen/components/0";
    static final String NAV=ROOT+"/components/0/parameters";
    OnboardingFeedbackTests() throws Exception {}
    ObjectNode tree(int step) throws Exception {
        var state=new OnboardingState(user,step,step,step,step>1?"Alex":null,step>1?25:null,
            step>3?"pickleball":null,step==5,step>2?"skipped":"unset",null,null,step==5?"skipped":"unset",null);
        return (ObjectNode)json.readTree(contract.response(contract.state(state,"fixture-onboarding-v2","onboarding-v2"),"onboarding-v2"));
    }
    ObjectNode node(ObjectNode tree,String pointer){return (ObjectNode)tree.at(pointer);}
    void valid(ObjectNode tree){contract.validateResponse(tree,"onboarding-v2");}
    void invalid(ObjectNode baseline,Consumer<ObjectNode> mutate){
        valid(baseline);var copy=baseline.deepCopy();mutate.accept(copy);
        assertThatThrownBy(()->valid(copy)).isInstanceOf(IllegalArgumentException.class).hasMessage("Invalid onboarding response");
    }
    @Test void allStatesHaveFeedbackAndTypedNavigationWithoutChangingBusinessState() throws Exception {
        for(int step=0;step<=5;step++) {
            var tree=tree(step);valid(tree);
            assertThat(tree.at(ROOT+"/parameters/messages").size()).isEqualTo(19);
            assertThat(tree.at(ROOT+"/parameters/requiredNativeState").asText()).isEqualTo("sessionVerified");
            assertThat(tree.at(NAV+"/brandSize").asText()).isEqualTo("compact");
            assertThat(tree.at(NAV+"/trailing/kind").asText()).isEqualTo(step>0 && step<5?"button":"caption");
            if(step>0 && step<5) assertThat(tree.at(NAV+"/trailing/action/operation").asText()).isEqualTo("back");
            assertThat(tree.at("/result/revision").asInt()).isEqualTo(step);
            assertThat(tree.at("/result/completed").asBoolean()).isEqualTo(step==5);
        }
    }
    @Test void oneSharedExampleProtectsCatalogAndTypedBackSerialization() throws Exception {
        var actual=tree(1);var path=Path.of("contracts/onboarding-v2/fixtures/basics.json");
        if(Boolean.getBoolean("updateFixtures")) Files.writeString(path,json.writerWithDefaultPrettyPrinter().writeValueAsString(actual)+"\n");
        assertThat(actual).isEqualTo(json.readTree(Files.readString(path)));
    }
    @Test void catalogIsClosedRequiredBoundedAndDoesNotChangeNativeAuthority() throws Exception {
        var base=tree(1);String path=ROOT+"/parameters/messages";
        for(String key:List.of("loading","retry","requestFailed")) {
            invalid(base,t->node(t,path).remove(key));
            invalid(base,t->node(t,path).put(key,""));
            invalid(base,t->node(t,path).put(key,"x".repeat(241)));
            invalid(base,t->node(t,path).put(key,4));
        }
        invalid(base,t->node(t,ROOT+"/parameters").remove("messages"));
        invalid(base,t->node(t,path).put("unknown","text"));
        invalid(base,t->node(t,ROOT+"/parameters").put("requiredNativeState","public"));
        var boundary=base.deepCopy();node(boundary,path).put("loading","🏀".repeat(240));valid(boundary);
        assertThat(boundary.at(NAV)).isEqualTo(base.at(NAV));
        assertThat(boundary.at("/result/completed")).isEqualTo(base.at("/result/completed"));
    }
    @Test void navigationRejectsUnknownAssetsActionsAndMalformedTrailing() throws Exception {
        var base=tree(1);
        invalid(base,t->node(t,NAV).put("brand","https://example.com/logo.png"));
        invalid(base,t->node(t,NAV).put("brandSize","huge"));
        invalid(base,t->node(t,NAV+"/trailing").put("icon","close"));
        invalid(base,t->node(t,NAV+"/trailing").put("accessibilityLabel",""));
        invalid(base,t->node(t,NAV+"/trailing").put("text","mixed union"));
        invalid(base,t->node(t,NAV+"/trailing/action").put("operation","savePhoto"));
        invalid(base,t->node(t,NAV+"/trailing/action").put("kind","navigate"));
        invalid(base,t->node(t,NAV).put("back",true));
        var styled=base.deepCopy();node(styled,NAV).put("brandSize","regular");
        node(styled,ROOT+"/components/0").putObject("presentation").put("spacing",32);valid(styled);
        invalid(styled,t->node(t,ROOT+"/components/0/presentation").put("spacing",33));
        invalid(styled,t->node(t,ROOT+"/components/0/presentation").put("spacing",1.5));
    }
    @Test void capabilitiesStayExplicitAndUploadErrorShapesRemainCompatible() throws Exception {
        var v2=tree(1);
        assertThatThrownBy(()->contract.validateResponse(v2)).hasMessage("Invalid onboarding response");
        var v1=json.readTree(Files.readString(Path.of("contracts/onboarding-v1/fixtures/basics.json")));
        contract.validateResponse(v1);
        assertThatThrownBy(()->contract.validateResponse(v1,"onboarding-v2")).hasMessage("Invalid onboarding response");
        assertThatThrownBy(()->contract.validateResponse(v2,"onboarding-v99")).hasMessage("Unsupported onboarding capability");
        for(var response:List.of(
            Map.of("version",1,"requestId","test","result",Map.of("userId",user,"photoId",user,"revision",1)),
            Map.of("version",1,"requestId","test","error",Map.of("code","storage_unavailable","message","Try again","retryable",true,"fieldErrors",Map.of())))) {
            assertThat(contract.response(response,"onboarding-v2")).isEqualTo(contract.response(response));
        }
    }
}
