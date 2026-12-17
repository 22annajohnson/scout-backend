package com.scout.backend;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.*;
import com.scout.backend.presentation.registry.PresentationRegistry;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class PresentationRegistryTests {
    private final ObjectMapper mapper=new ObjectMapper();
    @Test void concurrentContractsRetainOneSetOfSchemasAndIsolateValidationResults() throws Exception {
        var cases = Map.of(
            "auth-recovery-v1", "fixtures/new-password.json",
            "onboarding-v2", "fixtures/basics.json",
            "match-inbox-v1", "examples/inbox.json",
            "profile-builder-v1", "examples/profile.json");
        var start = new java.util.concurrent.CountDownLatch(1);
        try (var pool = java.util.concurrent.Executors.newFixedThreadPool(5)) {
            var jobs = new ArrayList<java.util.concurrent.Future<PresentationRegistry>>();
            for (int i = 0; i < 5; i++) jobs.add(pool.submit(() -> {
                start.await();
                var registry = PresentationRegistry.shared();
                for (var entry : cases.entrySet()) {
                    var valid = mapper.readTree(Path.of("contracts", entry.getKey(), entry.getValue()).toFile());
                    var invalid = ((ObjectNode) valid.deepCopy()).put("untrustedExtra", true);
                    registry.validate(entry.getKey(), valid);
                    assertThatThrownBy(() -> registry.validate(entry.getKey(), invalid))
                        .isInstanceOf(IllegalArgumentException.class);
                    registry.validate(entry.getKey(), valid);
                }
                return registry;
            }));
            start.countDown();
            var first = jobs.getFirst().get();
            for (var job : jobs) {
                var registry = job.get();
                assertThat(registry).isSameAs(first);
                for (var name : cases.keySet()) assertThat(registry.schema(name)).isSameAs(first.schema(name));
            }
        }
    }

    @Test void samePortableNodesWorkInAllActiveBodiesWithoutChangingProtectedSlots()throws Exception {
        var registry=PresentationRegistry.shared();
        var cases=Map.of(
            "auth-recovery-v1",List.of("contracts/auth-recovery-v1/fixtures/new-password.json","/components/0"),
            "onboarding-v2",List.of("contracts/onboarding-v2/fixtures/basics.json","/result/screen/components/0"),
            "swipe-v1",List.of("contracts/swipe-v1/examples/deck.json","/result/candidates/0/screen/components/0"),
            "match-inbox-v1",List.of("contracts/match-inbox-v1/examples/inbox.json","/result/screen/components/0"));
        var notice=mapper.readTree("""
            {"item":"AuthNotice","id":"portable.notice","version":1,"parameters":{"title":"Shared notice","detail":"Existing component in a different body.","tone":"info"}}
            """);
        var stats=mapper.readTree("""
            {"item":"StatGrid","id":"portable.stats","version":1,"parameters":{"columns":3,"items":[{"id":"matches","label":"Example","value":"1"}]}}
            """);
        for(var entry:cases.entrySet()) {
            var document=mapper.readTree(Files.readString(Path.of(entry.getValue().get(0))));
            validateBody(registry,entry.getKey(),document);
            var children=(ArrayNode)document.at(entry.getValue().get(1)+"/components");
            var stack=mapper.createObjectNode();stack.put("item","AuthStack");stack.put("id","portable.stack");stack.put("version",1);
            stack.putObject("parameters").put("spacing","spacious").put("leadingIcon","play");
            stack.putArray("components").add(stats.deepCopy()).add(notice.deepCopy());children.insert(0,stack);
            validateBody(registry,entry.getKey(),document);
            switch(entry.getKey()) {
                case "auth-recovery-v1" -> new com.scout.backend.presentation.ScreenContract().validateRecovery(document,true);
                case "onboarding-v2" -> new com.scout.backend.presentation.onboarding.OnboardingContract().validateResponse(document,"onboarding-v2",true);
                case "swipe-v1" -> new CheckedSwipeContract().validateResponse(document,true);
                case "match-inbox-v1" -> new com.scout.backend.presentation.swipe.MatchInboxContract().validate(document,true);
                default -> throw new AssertionError();
            }
            ((ObjectNode)stack.at("/components/0")).put("item","UnknownComponent");
            assertThatThrownBy(()->validateBody(registry,entry.getKey(),document)).isInstanceOf(IllegalArgumentException.class);
        }
        var auth=mapper.readTree(Files.readString(Path.of(cases.get("auth-recovery-v1").get(0))));
        JsonNode form=find(auth,"AuthForm");((ArrayNode)form.path("components")).add(stats);
        assertThatThrownBy(()->registry.validate("auth-recovery-v1",auth)).isInstanceOf(IllegalArgumentException.class);
    }
    @Test void typedJavaComposerMovesExistingComponentsAboveInboxWithoutLegacyChange()throws Exception {
        var composer=new com.scout.backend.presentation.swipe.MatchInboxComposer();
        var contract=new com.scout.backend.presentation.swipe.MatchInboxContract();
        var actor=UUID.fromString("10000000-0000-4000-8000-000000000001");
        var page=new com.scout.backend.presentation.swipe.MatchInboxController.PageView(actor,List.of(),List.of(),null,
            composer.compose(List.of(),"registry-example",true),composer.messages());
        var response=Map.of("version",1,"requestId","registry-example","result",page);
        var tree=mapper.readTree(contract.response(response,true));
        assertThat(tree.at("/result/screen/components/0/components/1/components/0/item").asText()).isEqualTo("AuthNotice");
        assertThat(tree.at("/result/screen/components/0/components/1/components/1/item").asText()).isEqualTo("StatGrid");
        assertThatThrownBy(()->contract.response(response)).isInstanceOf(IllegalArgumentException.class);
        assertThat(mapper.valueToTree(composer.compose(List.of(),"same",false)).toString())
            .isEqualTo(mapper.valueToTree(composer.compose(List.of(),"same")).toString());
    }
    @Test void negotiationIsExplicitAndUnknownRegistryFailsClosed() {
        assertThat(PresentationRegistry.negotiated(null,"auth-recovery-v1")).isFalse();
        assertThat(PresentationRegistry.negotiated("presentation-tree-v1","match-inbox-v1")).isTrue();
        assertThatThrownBy(()->PresentationRegistry.negotiated("presentation-tree-v1",null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->PresentationRegistry.negotiated("unknown","match-inbox-v1")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->PresentationRegistry.negotiated("presentation-tree-v1","auth-v1")).isInstanceOf(IllegalArgumentException.class);
    }
    private JsonNode find(JsonNode node,String item) {
        if(node.path("item").asText().equals(item))return node;
        for(var child:node){var found=find(child,item);if(found!=null)return found;}return null;
    }

    private void validateBody(PresentationRegistry registry,String capability,JsonNode document) throws Exception {
        if ("swipe-v1".equals(capability)) new CheckedSwipeContract().validateResponse(document,true);
        else registry.validate(capability,document);
    }
}
