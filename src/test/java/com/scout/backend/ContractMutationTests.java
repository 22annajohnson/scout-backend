package com.scout.backend;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.scout.backend.presentation.ScreenContract;
import java.util.function.Consumer;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

/** Mutations describe individual grammar boundaries; shared goldens independently anchor valid input. */
class ContractMutationTests {
    static ObjectNode node(JsonNode tree, String item) {
        if (tree.path("item").asText().equals(item)) return (ObjectNode) tree;
        for (JsonNode child : tree) { if (child.isContainerNode()) { var found = node(child, item); if (found != null) return found; } }
        return null;
    }
    static ObjectNode params(JsonNode tree, String item) { return (ObjectNode) node(tree,item).path("parameters"); }
    static ArrayNode children(JsonNode tree, String item) { return (ArrayNode) node(tree,item).path("components"); }
    static ObjectNode style(JsonNode tree) { return (ObjectNode)node(tree,"AuthScreen").path("presentation"); }
    static Arguments mutation(String version, String name, String error, Consumer<ObjectNode> edit) { return Arguments.of(version,name,error,edit); }
    static Stream<Arguments> mutations() {
        return Stream.of(
            mutation("v1","unknown-action","Invalid screen contract", t -> ((ObjectNode)params(t,"AuthActions").path("primary").path("action")).put("operation","auth.erase")),
            mutation("v1","duplicate-id","Invalid component tree", t -> node(t,"AuthForm").put("id",node(t,"AuthScreen").path("id").asText())),
            mutation("composition-v1","unknown-component","Invalid screen contract", t -> node(t,"AuthIntroduction").put("item","Unknown")),
            mutation("composition-v1","duplicate-field","Invalid screen contract", t -> {var f=children(t,"AuthForm"); ((ObjectNode)f.get(2).path("parameters")).put("field","password");}),
            mutation("composition-v1","duplicate-form","Duplicate singleton component", t -> {var f=node(t,"AuthForm").deepCopy(); rename(f,"copy."); children(t,"AuthScreen").add(f);}),
            mutation("composition-v1","credential-value","Invalid screen contract", t -> params(t,"AuthField").put("value","forbidden-test-value")),
            mutation("composition-v1","unsafe-navigation","Invalid screen contract", t -> ((ObjectNode)params(t,"AuthActions").path("primary").path("action")).put("url","https://untrusted.invalid")),
            mutation("composition-v1","missing-form","Invalid action composition", t -> {var notice=params(t,"AuthNotice").deepCopy(); var inner=node(t,"AuthForm"); inner.put("item","AuthNotice"); inner.remove("components"); inner.set("parameters",notice);}),
            mutation("composition-v1","duplicate-id","Invalid component tree", t -> node(t,"AuthForm").put("id",node(t,"AuthScreen").path("id").asText())),
            mutation("composition-v1","duplicate-footer","Invalid action composition", t -> {var a=node(t,"AuthActions").deepCopy(); ((ObjectNode)a.path("parameters")).put("placement","footer"); a.put("id","footer.one"); children(t,"AuthScreen").add(a); var b=a.deepCopy(); b.put("id","footer.two"); children(t,"AuthScreen").add(b);}),
            mutation("composition-v1","nested-navigation","Invalid screen contract", t -> {var nav=node(t,"AuthNavigation").deepCopy(); nav.put("id","nested.nav"); children(t,"AuthStack").add(nav);}),
            mutation("composition-v1","too-deep","Invalid component tree", t -> {var stack=node(t,"AuthStack"); for(int i=0;i<7;i++){var wrapper=stack.deepCopy(); wrapper.put("id","depth."+i); wrapper.set("components",new com.fasterxml.jackson.databind.ObjectMapper().createArrayNode().add(stack.path("components").get(0).deepCopy())); ((ArrayNode)stack.path("components")).set(0,wrapper); stack=wrapper;}}),
            mutation("composition-v2","raw-color","Invalid screen contract", t -> style(t).put("foreground","#ffffff")),
            mutation("composition-v2","unknown-property","Invalid screen contract", t -> style(t).put("opacity",0.5)),
            mutation("composition-v2","negative-padding","Invalid screen contract", t -> ((ObjectNode)style(t).path("padding")).put("top",-1)),
            mutation("composition-v2","excess-padding","Invalid screen contract", t -> ((ObjectNode)style(t).path("padding")).put("top",49)),
            mutation("composition-v2","fractional-spacing","Invalid screen contract", t -> style(t).put("spacing",1.5)),
            mutation("composition-v2","excess-spacing","Invalid screen contract", t -> style(t).put("spacing",33)),
            mutation("composition-v2","wrong-component-field","Invalid screen contract", t -> ((ObjectNode)node(t,"AuthNavigation").path("presentation")).put("spacing",12)),
            mutation("composition-v2","gradient-without-start","Invalid screen contract", t -> {var s=(ObjectNode)params(t,"AuthActions").path("primary").path("presentation"); s.remove("background"); s.put("backgroundEnd","accent.blue");}),
            mutation("composition-v2","progress-range","Invalid progress range", t -> params(t,"AuthProgress").put("current",5)),
            mutation("composition-v2","progress-zero-total","Invalid screen contract", t -> params(t,"AuthProgress").put("total",0)),
            mutation("composition-v2","progress-missing-label","Invalid screen contract", t -> params(t,"AuthProgress").remove("label")),
            mutation("composition-v2","progress-in-form","Invalid screen contract", t -> {var p=node(t,"AuthProgress").deepCopy(); p.put("id","form.progress"); children(t,"AuthForm").add(p);})
        );
    }
    static void rename(JsonNode n,String prefix) { if(n.has("id")) ((ObjectNode)n).put("id",prefix+n.path("id").asText()); for(JsonNode c:n) if(c.isContainerNode())rename(c,prefix); }
    static void validate(ScreenContract c,String version,JsonNode tree) { switch(version) {case "v1" -> c.validate(tree); case "composition-v1" -> c.validateComposition(tree); default -> c.validatePresentation(tree);} }
    @ParameterizedTest(name="{0}: {1}") @MethodSource("mutations")
    void rejectsSpecificBoundary(String version,String name,String error,Consumer<ObjectNode> edit) throws Exception {
        var c=new ScreenContract();
        String fixture=switch(version){case "v1" -> "auth-login"; case "composition-v1" -> "alternate-layout"; default -> "alternate";};
        var valid=Fixtures.read("/contracts/"+version+"/fixtures/"+fixture+".json");
        validate(c,version,valid);
        ObjectNode mutated=valid.deepCopy(); edit.accept(mutated);
        assertThatThrownBy(() -> validate(c,version,mutated)).as(name).isInstanceOf(IllegalArgumentException.class).hasMessage(error);
    }
    @Test void sharedBoundariesAndOmittedPresentationStayCompatible() throws Exception {
        var c=new ScreenContract();
        c.validatePresentation(Fixtures.read("/contracts/composition-v1/fixtures/alternate-layout.json"));
        assertThatThrownBy(() -> c.validateComposition(Fixtures.read("/contracts/composition-v1/fixtures/invalid/nested-footer.json"))).hasMessage("Invalid screen contract");
        assertThatThrownBy(() -> c.validatePresentation(Fixtures.read("/contracts/composition-v2/fixtures/invalid/unknown-token.json"))).hasMessage("Invalid screen contract");
    }
}
