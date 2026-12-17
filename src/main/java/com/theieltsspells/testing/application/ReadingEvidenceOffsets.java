package com.theieltsspells.testing.application;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Node;
import org.jsoup.nodes.TextNode;
import java.util.ArrayList;
import java.util.Locale;

/** Offsets use browser textContent (UTF-16), without Jsoup's inserted block whitespace. */
public final class ReadingEvidenceOffsets {
    record Range(int start, int end) {}
    private record Text(String value, ArrayList<Integer> starts, ArrayList<Integer> ends) {}

    public static String passageText(String html) {
        var result = new StringBuilder();
        appendText(Jsoup.parseBodyFragment(html == null ? "" : html).body(), result);
        return result.toString();
    }

    private static void appendText(Node node, StringBuilder result) {
        if (node instanceof TextNode text) result.append(text.getWholeText());
        for (var child : node.childNodes()) appendText(child, result);
    }

    static Range resolve(String text, Integer start, Integer end, String quote, String prefix, String suffix) {
        if (quote == null || quote.isBlank()) {
            return start != null && end != null && start >= 0 && end > start && end <= text.length()
                    ? new Range(start, end) : null;
        }
        var source = normalized(text);
        String needle = normalized(quote).value().trim();
        if (needle.isEmpty()) return null;
        if (start != null && end != null && start >= 0 && end <= text.length() && end > start
                && normalized(text.substring(start, end)).value().trim().equals(needle)) return new Range(start, end);
        String before = normalized(prefix == null ? "" : prefix).value().trim();
        String after = normalized(suffix == null ? "" : suffix).value().trim();
        int best = -1;
        double bestScore = -Double.MAX_VALUE;
        for (int index = source.value().indexOf(needle); index >= 0;
             index = source.value().indexOf(needle, index + 1)) {
            int finish = index + needle.length();
            double score = 0;
            if (!before.isEmpty() && source.value().substring(0, index).stripTrailing().endsWith(before)) score += 10;
            if (!after.isEmpty() && source.value().substring(finish).stripLeading().startsWith(after)) score += 10;
            if (start != null) score -= Math.min(Math.abs(source.starts().get(index) - start) / 1000.0, 2);
            if (score > bestScore) { best = index; bestScore = score; }
        }
        return best < 0 ? null : new Range(source.starts().get(best), source.ends().get(best + needle.length() - 1));
    }

    private static Text normalized(String text) {
        var value = new StringBuilder();
        var starts = new ArrayList<Integer>();
        var ends = new ArrayList<Integer>();
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if ("\u00ad\u200b\u200c\u200d\u2060\ufeff".indexOf(c) >= 0) continue;
            boolean space = Character.isWhitespace(c) || c == '\u00a0' || c == '\u202f';
            if (space && !value.isEmpty() && value.charAt(value.length() - 1) == ' ') {
                ends.set(ends.size() - 1, i + 1);
                continue;
            }
            String character = space ? " " : String.valueOf(c).toLowerCase(Locale.ROOT);
            value.append(character);
            for (int j = 0; j < character.length(); j++) { starts.add(i); ends.add(i + 1); }
        }
        return new Text(value.toString(), starts, ends);
    }
}
