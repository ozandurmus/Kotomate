package com.kotomate.modules;

import com.kotomate.vision.OcrWord;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Finds a party member's name among OCR words of the party list, so a TP clicks the right row whatever the party
 * order. Matching is fuzzy: case and symbols are ignored, letters OCR often mixes up (I/l/1/|, O/0) are folded together,
 * and a small edit distance is allowed.
 */
public final class PartyNameMatcher {

    /** Lowest similarity (0..1) accepted as the same name. */
    public static final double MIN_SIMILARITY = 0.72;

    private PartyNameMatcher() {
    }

    /** A matched name: its box (in the OCR image's coordinates) and how well it matched. */
    public record Hit(int x, int y, int width, int height, double score) {
        public int centerX() {
            return x + width / 2;
        }

        public int centerY() {
            return y + height / 2;
        }
    }

    /**
     * Best match of {@code nick} among single words and whole lines; a single word wins a tie, so the click lands on
     * the name rather than the middle of a longer line.
     */
    public static Optional<Hit> find(List<OcrWord> words, String nick) {
        if (words == null || words.isEmpty() || nick == null) return Optional.empty();
        String target = normalize(nick);
        if (target.isEmpty()) return Optional.empty();

        List<OcrWord> candidates = new ArrayList<>(words);
        Map<String, List<OcrWord>> lines = new LinkedHashMap<>();
        for (OcrWord w : words) lines.computeIfAbsent(w.line(), k -> new ArrayList<>()).add(w);
        for (List<OcrWord> line : lines.values()) {
            if (line.size() < 2) continue;
            int x0 = Integer.MAX_VALUE, y0 = Integer.MAX_VALUE, x1 = Integer.MIN_VALUE, y1 = Integer.MIN_VALUE;
            StringBuilder text = new StringBuilder();
            for (OcrWord w : line) {
                text.append(w.text());
                x0 = Math.min(x0, w.x());
                y0 = Math.min(y0, w.y());
                x1 = Math.max(x1, w.x() + w.width());
                y1 = Math.max(y1, w.y() + w.height());
            }
            candidates.add(new OcrWord(text.toString(), x0, y0, x1 - x0, y1 - y0, line.getFirst().line()));
        }

        Hit best = null;
        for (OcrWord c : candidates) {
            String s = normalize(c.text());
            if (s.isEmpty()) continue;
            double score = MageTpModule.similarity(s, target);
            if (s.length() > target.length() && s.contains(target)) score = Math.max(score, 0.95);
            if (score >= MIN_SIMILARITY && (best == null || score > best.score())) {
                best = new Hit(c.x(), c.y(), c.width(), c.height(), score);
            }
        }
        return Optional.ofNullable(best);
    }

    /** Lower case, letters and digits only, with OCR look-alikes folded (I, l, 1, | → l; 0 → o). */
    static String normalize(String s) {
        StringBuilder out = new StringBuilder(s.length());
        for (char ch : s.toLowerCase(Locale.ROOT).toCharArray()) {
            char c = switch (ch) {
                case 'i', '1', '|', '!' -> 'l';
                case '0' -> 'o';
                default -> ch;
            };
            if (Character.isLetterOrDigit(c)) out.append(c);
        }
        return out.toString();
    }
}
