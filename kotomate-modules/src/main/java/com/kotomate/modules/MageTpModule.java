package com.kotomate.modules;

import com.kotomate.core.action.Action;
import com.kotomate.core.action.ActionQueue;
import com.kotomate.core.config.ProfileConfig.PartyMember;
import com.kotomate.core.config.ProfileConfig.Point2D;
import com.kotomate.core.config.ProfileConfig.TpConfig;
import com.kotomate.core.snapshot.Snapshot;
import com.kotomate.input.InputProvider;
import com.kotomate.input.KeyCode;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.regex.Pattern;

/** Teleports party members on chat trigger (OCR driven) or on demand (pull whole party). */
public final class MageTpModule implements AutomationModule {
    static final double MIN_SIMILARITY = 0.72;
    private static final Pattern BRACKETS = Pattern.compile("\\[[^\\]]*\\]");
    private static final Pattern TIMESTAMP = Pattern.compile("\\b\\d{1,2}:\\d{2}(:\\d{2})?\\b");
    private static final Pattern NON_WORD = Pattern.compile("[^\\p{L}\\p{N}]+");

    private final InputProvider input;
    private final Supplier<TpConfig> tpSupplier;
    private final Supplier<KeyCode> mainBarSupplier;
    private final Map<String, Long> lastTpMs = new HashMap<>();
    /** Finds a nick in the party list on screen (OCR); used when the TP config has a party region. */
    private volatile Function<String, Optional<Point2D>> nameLocator = nick -> Optional.empty();

    public void setNameLocator(Function<String, Optional<Point2D>> locator) {
        this.nameLocator = locator != null ? locator : nick -> Optional.empty();
    }

    public MageTpModule(InputProvider input, Supplier<TpConfig> tpSupplier, Supplier<KeyCode> mainBarSupplier) {
        if (input == null) throw new IllegalArgumentException("input must not be null");
        if (tpSupplier == null) throw new IllegalArgumentException("tpSupplier must not be null");
        this.input = input;
        this.tpSupplier = tpSupplier;
        this.mainBarSupplier = mainBarSupplier != null ? mainBarSupplier : () -> null;
    }

    @Override
    public String name() {
        return "MageTpModule";
    }

    /** Chat OCR runs at its own cadence via {@link #evaluateChat}. */
    @Override
    public void evaluate(Snapshot snapshot, ActionQueue queue) {
    }

    public static Optional<PartyMember> matchChatTrigger(List<String> chatLines, List<String> triggerWords,
                                                         List<PartyMember> members) {
        if (chatLines == null || triggerWords == null || members == null) return Optional.empty();
        List<String> triggers = triggerWords.stream().filter(w -> w != null && !w.isBlank())
                .map(w -> w.strip().toLowerCase(Locale.ROOT)).toList();
        PartyMember best = null;
        double bestScore = -1;
        for (String raw : chatLines) {
            if (raw == null) continue;
            String line = TIMESTAMP.matcher(BRACKETS.matcher(raw).replaceAll(" ")).replaceAll(" ");
            int colon = line.indexOf(':');
            if (colon < 0) continue;
            String sender = line.substring(0, colon).strip().toLowerCase(Locale.ROOT);
            String message = line.substring(colon + 1).toLowerCase(Locale.ROOT);
            if (!hasTrigger(message, triggers)) continue;
            int sp = sender.lastIndexOf(' ');
            if (sp >= 0) sender = sender.substring(sp + 1);
            if (sender.isEmpty()) continue;
            for (PartyMember m : members) {
                if (m == null || !m.enabled() || m.nick() == null || m.nick().isBlank()) continue;
                String nick = m.nick().strip().toLowerCase(Locale.ROOT);
                double score = similarity(sender, nick);
                if (sender.contains(nick) || (sender.length() >= 3 && nick.contains(sender))) {
                    score = Math.max(score, 1.0);
                }
                if (score >= MIN_SIMILARITY && score > bestScore) {
                    best = m;
                    bestScore = score;
                }
            }
        }
        return Optional.ofNullable(best);
    }

    private static boolean hasTrigger(String message, List<String> triggers) {
        for (String token : NON_WORD.split(message)) {
            if (!token.isEmpty() && triggers.contains(token)) return true;
        }
        return false;
    }

    static double similarity(String a, String b) {
        int max = Math.max(a.length(), b.length());
        if (max == 0) return 1.0;
        return 1.0 - (double) levenshtein(a, b) / max;
    }

    static int levenshtein(String a, String b) {
        int[] prev = new int[b.length() + 1];
        int[] cur = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) prev[j] = j;
        for (int i = 1; i <= a.length(); i++) {
            cur[0] = i;
            for (int j = 1; j <= b.length(); j++) {
                int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                cur[j] = Math.min(Math.min(cur[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost);
            }
            int[] t = prev;
            prev = cur;
            cur = t;
        }
        return prev[b.length()];
    }

    public void evaluateChat(List<String> chatLines, long nowMs, ActionQueue queue) {
        TpConfig cfg = tpSupplier.get();
        if (cfg == null || !cfg.enabled() || chatLines == null) return;
        Optional<PartyMember> match = matchChatTrigger(freshLines(chatLines, nowMs), cfg.triggerWords(),
                cfg.members());
        if (match.isEmpty()) return;
        PartyMember m = match.get();
        if (!cfg.canReach(m)) return;
        synchronized (lastTpMs) {
            Long last = lastTpMs.get(m.nick());
            if (last != null && nowMs - last < cfg.cooldownMs()) return;
            if (queue.offer(tpAction("tp-" + m.nick(), 25, m, cfg))) {
                lastTpMs.put(m.nick(), nowMs);
                com.kotomate.core.logging.Log.info(MageTpModule.class, "sohbette tetik kelime: " + m.nick()
                        + " çekiliyor");
            }
        }
    }

    /** How long an already-handled chat line is ignored (it stays visible in the chat box for a while). */
    static final long SEEN_LINE_TTL_MS = 120_000;
    private final java.util.Map<String, Long> seenLines = new java.util.HashMap<>();

    /**
     * Chat lines not handled in the last {@link #SEEN_LINE_TTL_MS}; marks all given lines as seen. Lines are
     * compared without whitespace and case, since OCR spacing varies between frames.
     */
    synchronized List<String> freshLines(List<String> lines, long nowMs) {
        seenLines.values().removeIf(t -> nowMs - t >= SEEN_LINE_TTL_MS);
        List<String> fresh = new java.util.ArrayList<>();
        for (String line : lines) {
            if (line == null) continue;
            String key = line.replaceAll("\\s+", "").toLowerCase(Locale.ROOT);
            if (key.isEmpty()) continue;
            if (seenLines.putIfAbsent(key, nowMs) == null) fresh.add(line);
        }
        return fresh;
    }

    /** Enqueues one TP action per enabled party member that has a calibrated slot; returns the count. */
    public int pullParty(ActionQueue queue) {
        TpConfig cfg = tpSupplier.get();
        if (cfg == null) return 0;
        int count = 0;
        int i = 0;
        for (PartyMember m : cfg.members()) {
            if (!m.enabled() || !cfg.canReach(m)) continue;
            if (queue.offer(tpAction("tp-pull-" + i + "-" + m.nick(), 24, m, cfg))) count++;
            i++;
        }
        return count;
    }

    private Action tpAction(String id, int priority, PartyMember m, TpConfig cfg) {
        KeyCode tpBar = key(cfg.tpBarKey(), KeyCode.F1);
        KeyCode tpSlot = key(cfg.tpSlotKey(), KeyCode.DIGIT_8);
        KeyCode mainBar = mainBarSupplier.get();
        return new Action(id, priority, () -> {
            Optional<Point2D> target = targetOf(m, cfg);
            if (target.isEmpty()) {
                com.kotomate.core.logging.Log.warn(MageTpModule.class, m.nick()
                        + " parti listesinde bulunamadı, TP atlandı");
                return;
            }
            input.leftClick(target.get().x(), target.get().y());
            if (mainBar != null && !tpBar.equals(mainBar)) input.tap(tpBar);
            input.tap(tpSlot);
            if (cfg.returnToMainBar() && mainBar != null && !tpBar.equals(mainBar)) input.tap(mainBar);
        });
    }

    /**
     * Where to click for {@code m}: with a party region, the name is looked up on screen at TP time (the party order
     * may have changed) and nothing is clicked when it is not found; otherwise the saved slot point.
     */
    Optional<Point2D> targetOf(PartyMember m, TpConfig cfg) {
        if (cfg.partyRegion() != null) return nameLocator.apply(m.nick());
        if (m.slotX() > 0 && m.slotY() > 0) return Optional.of(new Point2D(m.slotX(), m.slotY()));
        return Optional.empty();
    }

    private static KeyCode key(String name, KeyCode fallback) {
        try {
            return KeyCode.valueOf(name);
        } catch (RuntimeException e) {
            return fallback;
        }
    }
}
