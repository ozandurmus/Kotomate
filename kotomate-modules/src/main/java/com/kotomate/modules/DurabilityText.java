package com.kotomate.modules;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads "Durability : 1645 / 11000 (14%)" from the OCR'd lines of an item tooltip. The word is matched loosely
 * ("Durabilty", "Durebiity", a comma or dot for the colon), and the line is only trusted when the current value is
 * not above the maximum and, if the percentage was read too, it agrees with the two numbers.
 */
public final class DurabilityText {
    /** Durability of one item: current and maximum (when repaired). */
    public record Durability(int current, int max) {
    }

    private static final Pattern LINE = Pattern.compile(
            "d\\s*u\\s*r\\w{3,10}\\W{0,4}?(\\d[\\d.,]*)\\s*[/7|iIl\\\\]\\s*(\\d[\\d.,]*)(?:\\D{0,3}(\\d{1,3})\\s*%)?",
            Pattern.CASE_INSENSITIVE);

    private DurabilityText() {
    }

    /** The first trustworthy durability line, or null. */
    public static Durability parse(List<String> lines) {
        if (lines == null) return null;
        for (String l : lines) {
            Durability d = parse(l);
            if (d != null) return d;
        }
        return null;
    }

    public static Durability parse(String line) {
        if (line == null) return null;
        Matcher m = LINE.matcher(line);
        while (m.find()) {
            Integer cur = number(m.group(1));
            Integer max = number(m.group(2));
            if (cur == null || max == null || max <= 0 || cur > max) continue;
            if (m.group(3) != null) {
                int pct = Integer.parseInt(m.group(3));
                double real = 100.0 * cur / max;
                if (Math.abs(real - pct) > 2) continue; // a misread digit
            }
            return new Durability(cur, max);
        }
        return null;
    }

    private static Integer number(String s) {
        String d = s.replaceAll("[.,]", "");
        if (d.isEmpty() || d.length() > 6) return null;
        return Integer.parseInt(d);
    }
}
