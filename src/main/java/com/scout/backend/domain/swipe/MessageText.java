package com.scout.backend.domain.swipe;

import java.nio.charset.StandardCharsets;

public final class MessageText {
    private MessageText() {}

    public static boolean valid(String text) {
        if (text == null || text.length() > 4000 || text.indexOf(0) >= 0
                || text.codePointCount(0, text.length()) > 2000
                || !StandardCharsets.UTF_8.newEncoder().canEncode(text)) return false;
        // Foundation also trims nonbreaking spaces, NEXT LINE and zero-width space.
        return text.codePoints().anyMatch(c -> !Character.isWhitespace(c)
                && !Character.isSpaceChar(c) && c != 0x85 && c != 0x200B);
    }
}
