package com.kotomate.modules.combatlog;

import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Turns one OCR'd line of the game's Info box into a {@link CombatEvent}. The keywords are matched loosely, since
 * the small coloured log font is often misread: "recieved" / "receivcd", "darnage", "Usinq", "fai1ed", missing or
 * extra brackets, and digits read as letters inside numbers (O for 0, l / I / | for 1, S for 5, B for 8). Lines
 * about damage the character itself took ("You received ...") are not attacks and give nothing.
 */
public final class CombatLogParser {
    /** A number as OCR gives it: at least one real digit, letters that look like digits, thousands separators. */
    private static final String NUM = "[0-9OoIl|SB,.']*[0-9][0-9OoIl|SB,.']*";
    private static final Pattern NUMBER = Pattern.compile(NUM);
    private static final Pattern FAILED = Pattern.compile("\\bf[a4][il1|!]{1,2}[e3]?[dt]\\b|\\bfail");
    private static final Pattern STOP = Pattern.compile("st[o0]p+\\w*\\s*[a4]t+[a4]c?k");
    private static final Pattern BEGIN = Pattern.compile("b[e3]g[il1|]n+[il1|]n[gq9]");
    private static final Pattern ATTACK_ON = Pattern.compile("[a4]t+[a4]c?k\\w*\\s+[o0]n\\s+(.+)$");
    private static final Pattern DAMAGE_WORD = Pattern.compile("d[a4@](?:rn|m|n){1,2}[a4@]?[gq9][e3c]?|\\bdmg\\b");
    private static final Pattern RECEIVED = Pattern.compile("\\br[e3c]{1,2}[cs][ei1l|]{1,3}[vu][e3c]?[dl]?\\b");
    private static final Pattern RESOURCE_AFTER = Pattern.compile("(" + NUM + ")\\s*\\(?\\s*([ms5h])\\.?\\s*p\\b");
    private static final Pattern RESOURCE_BEFORE = Pattern.compile("\\b([ms5h])\\.?\\s*p\\s*\\)?\\s*:?\\s*(" + NUM + ")");
    private static final Pattern USED = Pattern.compile("us[e3]d|c[o0]nsum");
    private static final Pattern USING = Pattern.compile("^\\W*us[il1|!]n[gq9]\\s*:?\\s*(.+)$");
    private static final Pattern YOU = Pattern.compile("^\\W*y[o0][uv]\\b");
    private static final Pattern TOO_FAR = Pattern.compile("t[o0]{1,2}\\s*f[a4]r");
    /**
     * Skills and items whose "Using ..." line is not an attack: movement and buff skills, potions, scrolls and
     * quest items (Sprint, Water of Favors, Potion of Sagacity ...). Their lines do not count as combo skills.
     */
    private static final Pattern NOT_ATTACK = Pattern.compile(
            "sp[rn][il1|!]?n+[il1|!]?[tf]|spnnt|p[o0]t+[il1|!]?[o0]n|w[a4]t[e3]r|scr[o0]l|m[il1|]n[o0]r|h[e3][a4]l|"
                    + "cur[e3]|r[e3]c[o0]v|g[a4]t[e3]|t[o0]wn|sw[il1|]ft|f[e3][e3]t|[e3]xp[e3]r[il1|]");

    private CombatLogParser() {
    }

    /** False for a skill name that is not an attack (Sprint, potions, scrolls, quest items ...). */
    public static boolean attackSkill(String name) {
        return name != null && !NOT_ATTACK.matcher(lower(name)).find();
    }

    /** The event of {@code line}, or empty when it is none of the known lines (or unreadable). */
    public static Optional<CombatEvent> parse(String line, long atMs) {
        if (line == null) return Optional.empty();
        String text = line.strip().replaceAll("\\s+", " ");
        if (text.isEmpty()) return Optional.empty();
        // Keyword copy: lower case char by char, so its indices are the same as the text's.
        String low = lower(text);

        Matcher dmg = DAMAGE_WORD.matcher(low);
        if (dmg.find()) return damage(text, low, dmg.start(), atMs);
        Matcher failed = FAILED.matcher(low);
        if (failed.find() && !low.contains("attack")) {
            String reason = TOO_FAR.matcher(low).find() ? CombatEvent.SkillFailed.TOO_FAR
                    : NOT_ATTACK.matcher(low.substring(0, failed.start())).find() ? CombatEvent.SkillFailed.NOT_ATTACK
                    : "";
            return Optional.of(new CombatEvent.SkillFailed(atMs, reason));
        }
        if (STOP.matcher(low).find()) return Optional.of(new CombatEvent.AttackStop(atMs));
        if (BEGIN.matcher(low).find()) {
            Matcher on = ATTACK_ON.matcher(low);
            String target = on.find() ? cleanName(text.substring(on.start(1))) : "";
            return Optional.of(new CombatEvent.AttackStart(target, atMs));
        }
        if (USED.matcher(low).find()) {
            Optional<CombatEvent> r = resource(text, low, atMs);
            if (r.isPresent()) return r;
        }
        Matcher using = USING.matcher(low);
        if (using.find()) {
            String name = cleanName(text.substring(using.start(1)));
            return name.isEmpty() ? Optional.empty() : Optional.of(new CombatEvent.SkillUsed(name, atMs));
        }
        return Optional.empty();
    }

    private static Optional<CombatEvent> damage(String text, String low, int damageAt, long atMs) {
        if (YOU.matcher(low).find()) return Optional.empty(); // damage the character took
        String before = low.substring(0, damageAt);
        Matcher rec = RECEIVED.matcher(before);
        int recAt = -1;
        int recEnd = 0;
        while (rec.find()) {
            recAt = rec.start();
            recEnd = rec.end();
        }
        // Numbers from the original text: upper-case S / B / O read for digits are told apart there.
        String numberPart = text.substring(recAt >= 0 ? recEnd : 0, damageAt);
        Integer amount = lastNumber(numberPart);
        if (amount == null) return Optional.empty();
        String target = recAt >= 0 ? cleanName(text.substring(0, recAt)) : "";
        return Optional.of(new CombatEvent.Damage(target, amount, atMs));
    }

    private static Optional<CombatEvent> resource(String text, String low, long atMs) {
        Matcher m = RESOURCE_AFTER.matcher(low);
        String num = null;
        String kind = null;
        if (m.find()) {
            num = text.substring(m.start(1), m.end(1));
            kind = m.group(2);
        } else {
            Matcher b = RESOURCE_BEFORE.matcher(low);
            if (b.find()) {
                kind = b.group(1);
                num = text.substring(b.start(2), b.end(2));
            }
        }
        if (num == null) return Optional.empty();
        Integer amount = number(num);
        if (amount == null) return Optional.empty();
        String k = switch (kind) {
            case "m" -> "MP";
            case "h" -> "HP";
            default -> "SP";
        };
        return Optional.of(new CombatEvent.ResourceUsed(amount, k, atMs));
    }

    /** The last number of {@code s}, OCR letters mended; null when none. */
    static Integer lastNumber(String s) {
        Matcher m = NUMBER.matcher(s);
        String last = null;
        while (m.find()) last = m.group();
        return last == null ? null : number(last);
    }

    /** "1,2O4" → 1204; null when it is not a sensible amount. */
    static Integer number(String token) {
        StringBuilder sb = new StringBuilder();
        for (char c : token.toCharArray()) {
            switch (c) {
                case 'O', 'o' -> sb.append('0');
                case 'I', 'l', '|' -> sb.append('1');
                case 'S' -> sb.append('5');
                case 'B' -> sb.append('8');
                case ',', '.', '\'' -> {
                }
                default -> {
                    if (c >= '0' && c <= '9') sb.append(c);
                    else return null;
                }
            }
        }
        if (sb.isEmpty() || sb.length() > 7) return null;
        return Integer.parseInt(sb.toString());
    }

    private static String lower(String s) {
        char[] c = s.toCharArray();
        for (int i = 0; i < c.length; i++) c[i] = Character.toLowerCase(c[i]);
        return new String(c);
    }

    /** Skill / mob name without brackets, quotes and trailing punctuation. */
    static String cleanName(String s) {
        String n = s.replaceAll("[\\[\\]{}()<>\"“”«»]", " ").replaceAll("\\s+", " ").strip();
        n = n.replaceAll("^[^\\p{L}\\p{N}]+", "").replaceAll("[^\\p{L}\\p{N}]+$", "");
        return n;
    }
}
