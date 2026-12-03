package com.minibank.ai;

import java.util.*;
import java.util.regex.Pattern;

/** One reading of extracted text, shared by chunking and answering so both see the same headings and rows. */
public final class DocumentText {
    public static final int CHUNK_SIZE = 1200;
    public enum Kind { BLANK, MARKDOWN_HEADING, HEADING, ROW, TEXT }
    public record Line(Kind kind, String text, int level) {}

    private static final Pattern BULLET = Pattern.compile("^(?:[•▪●◦‣*–-]|\\d+[.)]|[a-z][.)])\\s+.+");
    private static final Pattern REFERENCE = Pattern.compile("\\s*\\[\\d+(?:\\s*,\\s*\\d+)*]$");

    private DocumentText() {}

    public static List<Line> read(String text) {
        String[] lines = text.split("\\R");
        var result = new ArrayList<Line>();
        boolean open = false;
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i].strip(), next = "";
            for (int j = i + 1; j < lines.length && next.isEmpty(); j++) next = lines[j].strip();
            boolean continues = !next.isEmpty() && Character.isLowerCase(next.codePointAt(0));
            if (line.isEmpty()) {
                result.add(new Line(Kind.BLANK, "", 0));
                open = false;
            } else if (line.matches("#{1,6}\\s+.+")) {
                int level = line.indexOf(line.replaceFirst("^#+", ""));
                result.add(new Line(Kind.MARKDOWN_HEADING, line.substring(level).strip(), level));
                open = false;
            } else if (!open && !next.isEmpty() && !continues && heading(line)) {
                result.add(new Line(Kind.HEADING, line, 0));
            } else {
                boolean row = !continues && row(line);
                result.add(new Line(row ? Kind.ROW : Kind.TEXT, line, 0));
                open = !row && !line.matches(".*[.;!?]$");
            }
        }
        return result;
    }

    public static boolean bullet(String line) {
        return BULLET.matcher(line).matches();
    }

    private static boolean heading(String line) {
        String title = REFERENCE.matcher(line).replaceFirst("").replaceFirst("^\\d+[.)]\\s+", "");
        return line.length() <= 80 && !title.isEmpty() && Character.isUpperCase(title.codePointAt(0)) && !title.matches(".*(?:[\\d:|]|[.,;!?]$).*");
    }

    /** List items and table rows are complete without a full stop. */
    private static boolean row(String line) {
        return bullet(line) && line.length() <= 300 || line.length() <= 80 && REFERENCE.matcher(line).replaceFirst("").matches(".*[\\d:|].*");
    }
}
