package com.scout.backend;

import com.scout.backend.presentation.ScreenContract;
import com.scout.backend.presentation.composition.AuthLoginComposer;
import com.scout.backend.presentation.composition.ComponentPresentationComposer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;
import static com.scout.backend.presentation.composition.Components.*;
import static com.scout.backend.presentation.composition.Components.Color.*;
import static com.scout.backend.presentation.composition.CompositionContext.*;
import com.scout.backend.presentation.composition.CompositionContext;

class ComponentPresentationTests {
    private final ScreenContract contract = new ScreenContract();
    private final AuthLoginComposer composer = new AuthLoginComposer();
    ComponentPresentationTests() throws Exception {}
    private Map<String, Document> examples() {
        var defaults = composer.compose(CompositionContext.publicLogin(Capability.AUTH_COMPOSITION_V2), "fixture-presentation-v2");
        var root = (Screen)defaults.components().get(0);
        var intro = (Introduction)root.components().get(1);
        var actions = (Actions)root.components().get(3);
        var styledIntro = new Introduction(intro.id(), intro.parameters(), new Presentation(CYAN, PRIMARY, MINT,
                CLEAR, null, Padding.all(8), 20, Alignment.CENTER));
        var progress = new Progress("auth.progress", new ProgressParameters("YOUR SETUP / 2 OF 4",
                "Your setup, step two of four", 2, 4), new Presentation(PRIMARY, null, MINT, SUBTLE,
                BORDER, Padding.all(12), 12, Alignment.LEADING));
        var primary = new Button(actions.parameters().primary().label(), actions.parameters().primary().action(),
                new ButtonPresentation(PRIMARY, BLUE, null, Padding.all(20)));
        var alternate = new Document(1, "fixture-presentation-v2", new Template("auth_style_example", 1), List.of(
            new Screen(root.id(), root.parameters(), List.of(root.components().get(0), styledIntro, progress,
                    root.components().get(2), new Actions(actions.id(), new ActionsParameters(primary,
                        actions.parameters().secondary(), Placement.FOOTER), actions.presentation())),
                new Presentation(PRIMARY, null, MINT, CANVAS, null, new Padding(12, 32, 12, 32), 12, Alignment.LEADING))));
        var examples = new LinkedHashMap<String, Document>();
        examples.put("default", defaults);
        examples.put("alternate", new ComponentPresentationComposer().apply(alternate));
        examples.put("omitted-presentation", composer.compose(CompositionContext.publicLogin(Capability.AUTH_COMPOSITION_V1), "fixture-presentation-v2"));
        return examples;
    }
    @Test void typedPresentationMatchesSharedGoldens() throws Exception {
        for (var example : examples().entrySet()) {
            var actual = contract.serialize(example.getValue());
            contract.validatePresentation(actual);
            if (Boolean.getBoolean("scout.updateGoldens")) {
                Files.writeString(Path.of("contracts/composition-v2/fixtures/" + example.getKey() + ".json"), actual.toPrettyString()+"\n");
            } else assertThat(actual).as(example.getKey()).isEqualTo(Fixtures.read("/contracts/composition-v2/fixtures/"+example.getKey()+".json"));
        }
    }
    @Test void styleAndProgressRequireNewCapability() {
        var styled = contract.serialize(examples().get("default"));
        assertThatThrownBy(() -> contract.validateComposition(styled)).isInstanceOf(IllegalArgumentException.class);
        var old = contract.serialize(examples().get("omitted-presentation"));
        contract.validateComposition(old);
        assertThat(old.findValues("presentation")).isEmpty();
        assertThat(old.toString()).doesNotContain("AuthProgress");
    }
    @Test void rejectsUnsafeStyleAndProgressFixtures() throws Exception {
        for (String name : new String[]{"unknown-token", "raw-color", "unknown-property", "negative-padding", "excess-padding",
                "fractional-spacing", "excess-spacing", "wrong-component-field", "gradient-without-start", "progress-range", "progress-zero-total", "progress-missing-label", "progress-in-form"}) {
            assertThatThrownBy(() -> contract.validatePresentation(Fixtures.read("/contracts/composition-v2/fixtures/invalid/"+name+".json")))
                .as(name).isInstanceOf(IllegalArgumentException.class);
        }
    }
    @Test void acceptsDocumentedBoundsAndCompleteServerProgressText() {
        var tree = (com.fasterxml.jackson.databind.node.ObjectNode)contract.serialize(examples().get("alternate"));
        var root = tree.path("components").get(0);
        var style = (com.fasterxml.jackson.databind.node.ObjectNode)root.path("presentation");
        style.put("spacing",32);
        ((com.fasterxml.jackson.databind.node.ObjectNode)style.path("padding")).put("top",48);
        var progress = (com.fasterxml.jackson.databind.node.ObjectNode)root.path("components").get(2).path("parameters");
        progress.put("current",0);progress.put("total",12);
        progress.put("label","PRÉPARATION");progress.put("accessibilityLabel","Préparation : aucune étape terminée");
        contract.validatePresentation(tree);
        assertThat(progress.path("label").asText()).isEqualTo("PRÉPARATION");
    }
}
