package com.minibank.ai.orchestrator.graph;

import java.util.*;
import java.util.regex.Pattern;

/** Replaces account identifiers with ID1, ID2, ... so the model never sees, miscopies or invents one. */
record Identifiers(String text, List<String> values) {
    private static final Pattern IDENTIFIER = Pattern.compile("(?i)(?<![a-z0-9])(?:[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}|MB[0-9]{16})(?![a-z0-9])");

    static Identifiers mask(String message) {
        List<String> values = new ArrayList<>();
        String text = IDENTIFIER.matcher(message).replaceAll(match -> {
            if (!values.contains(match.group())) values.add(match.group());
            return "ID" + (values.indexOf(match.group()) + 1);
        });
        return new Identifiers(text, List.copyOf(values));
    }

    /** The identifier behind a placeholder; other text is returned unchanged. */
    String resolve(String reference) {
        for (int i = 0; i < values.size(); i++) if (reference.equals("ID" + (i + 1))) return values.get(i);
        return reference;
    }
}
