package com.example.panel.model.dialog;

import java.util.StringJoiner;

/** Display compatibility for descriptions saved before the compact follow-up label. */
final class DialogProblemText {
    private static final String LEGACY_FOLLOW_UP = "Уточнение после ответов на вопросы:";

    private DialogProblemText() {}

    static String forDisplay(String value) {
        if (value == null || !value.contains(LEGACY_FOLLOW_UP)) return value;
        var display = new StringJoiner("\n\nУточнение:\n");
        for (String part : value.split(LEGACY_FOLLOW_UP, -1)) display.add(part.strip());
        return display.toString().strip();
    }
}
