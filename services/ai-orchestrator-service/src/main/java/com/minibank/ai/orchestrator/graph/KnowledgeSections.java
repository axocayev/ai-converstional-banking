package com.minibank.ai.orchestrator.graph;

import java.util.*;
import java.util.regex.Pattern;
import com.minibank.ai.DocumentText;
import com.minibank.ai.DocumentText.*;

/** Splits unnumbered text into headed passages made of complete sentences, list items and table rows. */
final class KnowledgeSections {
    /** The heading is used for matching; the title lines are the part of it that is quoted. */
    record Section(String heading, String title, String body) {
        String passage() {
            return title.isEmpty() ? body : title + "\n" + body;
        }
    }

    private static final Pattern SENTENCE_END = Pattern.compile("[.;!?](?=\\s|$)");

    private KnowledgeSections() {}

    static List<Section> split(String text, String storedHeading) {
        var sections = new ArrayList<Section>();
        String stored = storedHeading == null ? "" : storedHeading, heading = "", title = "";
        boolean afterHeading = false;
        var body = new ArrayList<Line>();
        String value = withoutLeadingFragment(text);
        for (var line : DocumentText.read(value)) {
            switch (line.kind()) {
                case BLANK -> {
                    if (!body.isEmpty()) {
                        add(sections, stored, heading, title, body, false);
                        title = "";
                    }
                }
                case MARKDOWN_HEADING, HEADING -> {
                    add(sections, stored, heading, title, body, false);
                    boolean quoted = line.kind() == Kind.HEADING;
                    heading = afterHeading ? heading + " › " + line.text() : line.text();
                    title = !quoted ? "" : afterHeading && !title.isEmpty() ? title + "\n" + line.text() : line.text();
                    afterHeading = true;
                }
                default -> {
                    body.add(line);
                    afterHeading = false;
                }
            }
        }
        add(sections, stored, heading, title, body, possiblyCut(text));
        return List.copyOf(sections);
    }

    /** True when the passage ends with a whole list item or table row of the source. */
    static boolean endsWithRow(String source, String passage) {
        var lines = DocumentText.read(source);
        String last = passage.substring(passage.lastIndexOf('\n') + 1);
        for (int i = 0; i < lines.size(); i++)
            if (lines.get(i).kind() == Kind.ROW && last.endsWith(lines.get(i).text()) && !(i == lines.size() - 1 && possiblyCut(source))) return true;
        return false;
    }

    /** Documents indexed before sentence-aware chunking may end in the middle of a word. */
    private static boolean possiblyCut(String text) {
        return text.length() >= DocumentText.CHUNK_SIZE - 10;
    }

    private static void add(List<Section> sections, String stored, String heading, String title, List<Line> lines, boolean cut) {
        var text = new StringBuilder();
        int complete = 0;
        for (int i = 0; i < lines.size(); i++) {
            var line = lines.get(i);
            if (i > 0) {
                boolean newLine = lines.get(i - 1).kind() == Kind.ROW || DocumentText.bullet(line.text());
                text.append(newLine ? "\n" : text.charAt(text.length() - 1) == '-' ? "" : " ");
            }
            text.append(line.text());
            if (line.kind() == Kind.ROW && !(cut && i == lines.size() - 1)) complete = text.length();
        }
        lines.clear();
        var ends = SENTENCE_END.matcher(text);
        while (ends.find()) complete = Math.max(complete, ends.end());
        String full = heading.isEmpty() || stored.contains(heading) ? stored : stored.isEmpty() ? heading : stored + " › " + heading;
        if (complete > 0) sections.add(new Section(full, title, text.substring(0, complete)));
    }

    private static String withoutLeadingFragment(String text) {
        String value = text.strip();
        if (value.isEmpty() || !Character.isLowerCase(value.codePointAt(0))) return value;
        var end = SENTENCE_END.matcher(value);
        return end.find() ? value.substring(end.end()).strip() : "";
    }
}
