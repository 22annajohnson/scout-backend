package com.scout.backend;
import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.*;
import com.scout.backend.domain.profile.*;
import com.scout.backend.presentation.profile.*;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class ProfileContractTests {
    private final ObjectMapper json=new ObjectMapper();
    private JsonNode example()throws Exception {
        var draft=new ProfileDraft("Alex",28,"pickleball",List.of(UUID.fromString("30000000-0000-4000-8000-000000000001")),"",null,null,Set.of(),new ProfileDraft.Location(40.78,-73.97,25),null);
        var composer=new ProfileComposer();
        return json.valueToTree(Map.of("version",1,"requestId","profile-example","result",Map.of("userId","10000000-0000-4000-8000-000000000001","revision",0,"onboardingCompleted",true,"published",false,"canSwipe",false,"nextSection","photosBio","draft",ProfileContract.mobileDraft(draft),"screens",composer.screens(draft,"profile-example"),"messages",composer.messages())));
    }
    @Test void oneRepresentativeMultiScreenComposition()throws Exception {
        var tree=example();var contract=new ProfileContract();contract.validate(tree);
        var file=Path.of("contracts/profile-builder-v1/examples/profile.json");
        if(Boolean.getBoolean("updateProfileGolden")){Files.createDirectories(file.getParent());Files.writeString(file,json.writerWithDefaultPrettyPrinter().writeValueAsString(tree)+"\n");}
        assertThat(tree).isEqualTo(json.readTree(Files.readString(file)));
        assertThat(json.readTree(contract.response(tree))).isEqualTo(tree);
    }
    @Test void radiusUsesMilesAcrossTheMobileBoundary() throws Exception {
        var contract = new ProfileContract();
        String body = """
            {"operation":"saveLocation","expectedRevision":0,"idempotencyKey":"10000000-0000-4000-8000-000000000001",
             "location":{"latitude":40.78,"longitude":-73.97,"radiusMiles":40}}
            """;
        for (int miles=1; miles<=62; miles++) {
            var saved=contract.command(body.replace(":40}",":"+miles+"}"));
            var draft=example().at("/result/draft").deepCopy();
            ((ObjectNode)draft).set("location",saved.get("location"));
            assertThat(ProfileContract.mobileDraft(ProfileValues.read(draft)).at("/location/radiusMiles").asInt()).isEqualTo(miles);
        }
        assertThatThrownBy(()->contract.command(body.replace("radiusMiles","radiusKm"))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->contract.command(body.replace(":40}",":63}"))).isInstanceOf(IllegalArgumentException.class);
    }
    @Test void semanticBoundaryMutationsRejectAfterValidBaseline()throws Exception {
        var contract=new ProfileContract();var baseline=example();contract.validate(baseline);
        var invalid=baseline.deepCopy();((ObjectNode)invalid.at("/result/screens/game/components/0/components/2/parameters")).put("multiple",true);
        assertThatThrownBy(()->contract.validate(invalid)).isInstanceOf(IllegalArgumentException.class);
        var wrongDay=baseline.deepCopy();((ObjectNode)wrongDay.at("/result/screens/days/0/screen/components/0/components/3/parameters/binding")).put("day",2);
        assertThatThrownBy(()->contract.validate(wrongDay)).isInstanceOf(IllegalArgumentException.class);
        var publish=baseline.deepCopy();var action=(ObjectNode)publish.at("/result/screens/days/0/screen/components/0/components/4/parameters/buttons/0/action");action.removeAll();action.put("kind","submit").put("operation","profile.publish");
        assertThatThrownBy(()->contract.validate(publish)).isInstanceOf(IllegalArgumentException.class);
    }
}
