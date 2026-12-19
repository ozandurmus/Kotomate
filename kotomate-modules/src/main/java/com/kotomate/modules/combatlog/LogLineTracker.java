package com.kotomate.modules.combatlog;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Finds the lines of a scrolling log that are new since the previous read. The box shows the last few lines with
 * the newest at the bottom, so the new read is the previous one moved up by some lines plus new lines below: the
 * longest tail of the previous read that matches the head of this read is the part already seen. Lines are
 * compared loosely (letters and digits only, a few OCR differences allowed), since one line rarely OCRs the same
 * twice. With no overlap at all every line counts as new (the box scrolled further than its height).
 *
 * <p>Limit: lines carry no time, so when the same lines repeat in the same order (no number differs), a scroll by
 * exactly that repeat cannot be told from "nothing new"; damage numbers normally differ, which avoids it.
 */
public final class LogLineTracker {
    /** Lines this alike (0..1, edit distance) are the same line read twice. */
    static final double SAME_LINE = 0.8;

    private List<String> previous = List.of();

    /** The lines of {@code current} (top to bottom) not seen in the previous read, in order. */
    public synchronized List<String> newLines(List<String> current) {
        List<String> cur = new ArrayList<>();
        for (String l : current) {
            if (l != null && !key(l).isEmpty()) cur.add(l);
        }
        int overlap = overlap(previous, cur);
        previous = List.copyOf(cur);
        return List.copyOf(cur.subList(overlap, cur.size()));
    }

    public synchronized void reset() {
        previous = List.of();
    }

    /** Most lines of junk OCR may add in front of a line ("NY Spnnt failed", "bad Spnint failed"). */
    static final int MAX_JUNK_PREFIX = 4;

    /**
     * Longest k with the last k lines of {@code prev} matching the first k lines of {@code cur}; from 3 lines on,
     * one pair in four may differ (a line misread in one of the two reads).
     */
    static int overlap(List<String> prev, List<String> cur) {
        for (int k = Math.min(prev.size(), cur.size()); k > 0; k--) {
            int allowed = k >= 3 ? Math.max(1, k / 4) : 0;
            int misses = 0;
            for (int i = 0; i < k && misses <= allowed; i++) {
                if (!same(prev.get(prev.size() - k + i), cur.get(i))) misses++;
            }
            if (misses <= allowed) return k;
        }
        return 0;
    }

    static boolean same(String a, String b) {
        String x = key(a);
        String y = key(b);
        if (x.equals(y)) return true;
        int max = Math.max(x.length(), y.length());
        if (max == 0) return true;
        // A different number is a different line ("received 1204" vs "received 1240"): digits must agree.
        if (!x.replaceAll("\\D", "").equals(y.replaceAll("\\D", ""))) return false;
        x = letters(x);
        y = letters(y);
        if (alike(x, y)) return true;
        // OCR junk in front of one of the two ("NY Spnnt failed"): compare the longer one's end.
        String longer = x.length() >= y.length() ? x : y;
        String shorter = longer == x ? y : x;
        int extra = longer.length() - shorter.length();
        return shorter.length() >= 6 && extra > 0 && extra <= MAX_JUNK_PREFIX
                && alike(longer.substring(extra), shorter);
    }

    private static boolean alike(String x, String y) {
        int max = Math.max(x.length(), y.length());
        return max == 0 || 1.0 - (double) distance(x, y) / max >= SAME_LINE;
    }

    /** Letters OCR often reads as one: "ri" as "n" (Sprint / Spnnt), "rn" as "m" (damage / darnage). */
    static String letters(String key) {
        return key.replace("ri", "n").replace("rn", "m");
    }

    static String key(String s) {
        return s.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]", "");
    }

    private static int distance(String a, String b) {
        int[] prev = new int[b.length() + 1];
        int[] cur = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) prev[j] = j;
        for (int i = 1; i <= a.length(); i++) {
            cur[0] = i;
            for (int j = 1; j <= b.length(); j++) {
                int c = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                cur[j] = Math.min(Math.min(cur[j - 1] + 1, prev[j] + 1), prev[j - 1] + c);
            }
            int[] t = prev;
            prev = cur;
            cur = t;
        }
        return prev[b.length()];
    }
}
