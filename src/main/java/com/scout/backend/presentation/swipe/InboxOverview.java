package com.scout.backend.presentation.swipe;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.scout.backend.presentation.composition.Components.Color;
import com.scout.backend.presentation.composition.Components.Padding;
import static com.scout.backend.presentation.composition.Components.Color.*;

@JsonInclude(JsonInclude.Include.NON_NULL)
record InboxOverview(String all, String newMatches, String startChat, String conversations,
                     String updates, String emptyNew, String dismissLabel, Styles styles) {
    record Heading(Color foreground, int fontSize) {}
    record Filter(Color foreground, int fontSize, int cornerRadius) {}
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record Card(Color foreground, Color secondaryForeground, Color accent, Color background,
                Padding padding, int spacing, int cornerRadius, int fontSize, int secondarySize) {}
    record Styles(Heading updatesHeading, Heading sectionHeading, Filter filter, Filter selectedFilter,
                  Card updateCard, Card starter, Card row, Card messageBanner) {}

    // Omitted backgrounds preserve the native panel material and selection tint.
    private static final Styles STYLES = new Styles(
        new Heading(MINT, 12), new Heading(PRIMARY, 19),
        new Filter(PRIMARY, 14, 14), new Filter(CYAN, 14, 14),
        new Card(PRIMARY, SECONDARY, CYAN, null, new Padding(6,16,16,16), 6, 20, 17, 15),
        new Card(PRIMARY, SECONDARY, null, null, Padding.all(12), 6, 18, 14, 12),
        new Card(PRIMARY, SECONDARY, MINT, null, new Padding(16,12,16,12), 12, 16, 17, 13),
        new Card(MINT, PRIMARY, null, null, Padding.all(12), 4, 20, 17, 17));

    static InboxOverview forHeader(String header) {
        boolean styled = "overview-v2".equals(header);
        if (!styled && !"overview-v1".equals(header)) return null;
        return new InboxOverview("All","New","Start a chat","Conversations","Updates","No new matches yet.",
            styled ? "Dismiss" : null, styled ? STYLES : null);
    }
}
