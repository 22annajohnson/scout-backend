package com.scout.backend.presentation.composition;

import java.util.List;
import static com.scout.backend.presentation.composition.Components.*;
import static com.scout.backend.presentation.composition.Components.Color.*;

/** Server-selected defaults. Native resolves semantic tokens; it does not invent screen copy or styles. */
public final class ComponentPresentationComposer {
    public Document apply(Document document) {
        return new Document(document.version(), document.requestId(), document.template(), children(document.components()));
    }
    private List<Component> children(List<Component> nodes) { return nodes.stream().map(this::apply).toList(); }
    private List<com.scout.backend.presentation.registry.PresentationNode> bodyChildren(List<? extends com.scout.backend.presentation.registry.PresentationNode> nodes) {
        return nodes.stream().map(node -> node instanceof Component component ? apply(component) : node).toList();
    }
    public Component apply(Component node) {
        return switch (node) {
            case Screen n -> new Screen(n.id(), n.parameters(), bodyChildren(n.components()), defaults(n));
            case Stack n -> new Stack(n.id(), n.parameters(), bodyChildren(n.components()), defaults(n));
            case Navigation n -> new Navigation(n.id(), n.parameters(), defaults(n));
            case Introduction n -> new Introduction(n.id(), n.parameters(), defaults(n));
            case Notice n -> new Notice(n.id(), n.parameters(), defaults(n));
            case Form n -> new Form(n.id(), new FormParameters(n.parameters().mode(), button(n.parameters().secondary(), false)), children(n.components()), defaults(n));
            case Field n -> new Field(n.id(), n.parameters(), defaults(n));
            case Actions n -> new Actions(n.id(), new ActionsParameters(button(n.parameters().primary(), true), button(n.parameters().secondary(), false), n.parameters().placement()), defaults(n));
            case Legal n -> new Legal(n.id(), n.parameters(), defaults(n));
            case Progress n -> new Progress(n.id(), n.parameters(), defaults(n));
            default -> throw new IllegalArgumentException("Auth presentation defaults require auth components");
        };
    }
    private Button button(Button button, boolean primary) {
        if (button == null) return null;
        return new Button(button.label(), button.action(), button.presentation() != null ? button.presentation()
                : primary ? new ButtonPresentation(INVERSE, MINT, BLUE, Padding.all(16))
                : new ButtonPresentation(CYAN, CLEAR, null, Padding.all(12)));
    }
    private Presentation defaults(Component node) {
        // Explicit per-component values preserve the established native visual hierarchy.
        return switch (node) {
            case Screen n -> existing(n.presentation(), new Presentation(PRIMARY, null, CYAN, CANVAS, null, Padding.all(24), 16, Alignment.LEADING));
            case Stack n -> existing(n.presentation(), new Presentation(PRIMARY, null, null, CLEAR, null, Padding.all(0), n.parameters().spacing() == Spacing.COMPACT ? 8 : 16, Alignment.LEADING));
            case Navigation n -> existing(n.presentation(), new Presentation(PRIMARY, null, null, CLEAR, null, Padding.all(0), null, Alignment.LEADING));
            case Introduction n -> existing(n.presentation(), new Presentation(PRIMARY, SECONDARY, MINT, CLEAR, null, Padding.all(0), 12, Alignment.LEADING));
            case Notice n -> existing(n.presentation(), new Presentation(PRIMARY, SECONDARY, CYAN, ELEVATED, BORDER, Padding.all(20), 8, Alignment.LEADING));
            case Form n -> existing(n.presentation(), new Presentation(PRIMARY, null, null, ELEVATED, BORDER, Padding.all(20), 16, Alignment.LEADING));
            case Field n -> existing(n.presentation(), new Presentation(PRIMARY, SECONDARY, CYAN, GLASS, BORDER, new Padding(0, 16, 0, 16), 8, Alignment.LEADING));
            case Actions n -> existing(n.presentation(), new Presentation(null, null, null, CLEAR, null, Padding.all(0), 8, Alignment.LEADING));
            case Legal n -> existing(n.presentation(), new Presentation(SECONDARY, null, CYAN, CLEAR, null, Padding.all(0), 8, Alignment.LEADING));
            case Progress n -> existing(n.presentation(), new Presentation(SECONDARY, null, CYAN, CLEAR, BORDER, Padding.all(0), 8, Alignment.LEADING));
            default -> throw new IllegalArgumentException("Auth presentation defaults require auth components");
        };
    }
    private Presentation existing(Presentation value, Presentation defaults) { return value == null ? defaults : value; }
}
