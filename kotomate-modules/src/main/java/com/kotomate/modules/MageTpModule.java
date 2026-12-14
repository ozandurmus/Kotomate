package com.kotomate.modules;

import com.kotomate.core.action.Action;
import com.kotomate.core.action.ActionQueue;
import com.kotomate.core.action.ActionSteps;
import com.kotomate.core.config.ProfileConfig.PartyMember;
import com.kotomate.core.config.ProfileConfig.Point2D;
import com.kotomate.core.config.ProfileConfig.TpConfig;
import com.kotomate.core.logging.Log;
import com.kotomate.core.snapshot.Snapshot;
import com.kotomate.input.InputProvider;
import com.kotomate.input.KeyCode;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.LongConsumer;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.regex.Pattern;

/**
 * Teleports party members on a chat request (OCR driven) or on demand (pull whole party).
 *
 * <p>Safety rules, in order: a chat line is handled once (the chat is followed as a scrolling list, see
 * {@link ChatTail}); a request must be a known member writing only a trigger word; a member is locked for
 * {@link TpConfig#cooldownMs()} (at least {@link TpConfig#DEFAULT_LOCK_MS}) after a TP; the member is clicked where its
 * name is now in the party list and the TP key is pressed only when the selection is confirmed; then the action waits
 * {@link TpConfig#castMs()} so nothing else (except potions) is pressed during the cast. When unsure, no TP and a log
 * line saying why.
 */
public final class MageTpModule implements AutomationModule {
    /** Lowest nick similarity for a chat sender. */
    static final double MIN_SIMILARITY = 0.80;
    /** Actions above this priority (potions) may still run while waiting for the cast. */
    static final int CAST_WAIT_YIELD_ABOVE = 18;
    /** Time for the game to show the new party selection after the click. */
    static final long SELECT_SETTLE_MS = 150;
    private static final Pattern BRACKETS = Pattern.compile("\\[[^\\]]*\\]");
    private static final Pattern TIMESTAMP = Pattern.compile("\\b\\d{1,2}:\\d{2}(:\\d{2})?\\b");
    /** Characters OCR commonly reads in place of the ':' after the sender's name. */
    private static final String COLON_MISREADS = "elj";

    private final InputProvider input;
    private final Supplier<TpConfig> tpSupplier;
    private final Supplier<KeyCode> mainBarSupplier;
    private final LongConsumer pause;
    private final Map<String, Long> lastTpMs = new HashMap<>();
    private final ChatTail chatTail = new ChatTail();
    /** Finds a nick in the party list on screen; used when the TP config has a party region. */
    private volatile Function<String, Optional<Point2D>> nameLocator = nick -> Optional.empty();
    /** Confirms, after the click, that the clicked party row is now the selected one. */
    private volatile Predicate<Point2D> selectionCheck = p -> true;

    public MageTpModule(InputProvider input, Supplier<TpConfig> tpSupplier, Supplier<KeyCode> mainBarSupplier) {
        this(input, tpSupplier, mainBarSupplier, RepairSwapModule::sleep);
    }

    public MageTpModule(InputProvider input, Supplier<TpConfig> tpSupplier, Supplier<KeyCode> mainBarSupplier,
                        LongConsumer pause) {
        if (input == null) throw new IllegalArgumentException("input must not be null");
        if (tpSupplier == null) throw new IllegalArgumentException("tpSupplier must not be null");
        this.input = input;
        this.tpSupplier = tpSupplier;
        this.mainBarSupplier = mainBarSupplier != null ? mainBarSupplier : () -> null;
        this.pause = pause != null ? pause : RepairSwapModule::sleep;
    }

    public void setNameLocator(Function<String, Optional<Point2D>> locator) {
        this.nameLocator = locator != null ? locator : nick -> Optional.empty();
    }

    /** Runs before a TP touches the party list (e.g. close the inventory, hold item swaps). */
    private volatile Runnable beforeTp = () -> { };
    /** Runs after the TP, also when it was skipped (e.g. reopen the inventory, resume item swaps). */
    private volatile Runnable afterTp = () -> { };

    public void setAroundTp(Runnable before, Runnable after) {
        this.beforeTp = before != null ? before : () -> { };
        this.afterTp = after != null ? after : () -> { };
    }

    public void setSelectionCheck(Predicate<Point2D> check) {
        this.selectionCheck = check != null ? check : p -> true;
    }

    @Override
    public String name() {
        return "MageTpModule";
    }

    /** Chat OCR runs at its own cadence via {@link #evaluateChat}. */
    @Override
    public void evaluate(Snapshot snapshot, ActionQueue queue) {
    }

    /** Forget the chat seen so far (on start): lines already on screen are old and must not trigger. */
    public void resetChat() {
        chatTail.reset();
    }

    /**
     * The member asking for a TP in {@code line}, or empty. The line must start (allowing a few junk characters OCR
     * adds in front) with a known, enabled member's nick, and the rest must be only a trigger word: "tp" counts,
     * "tp atar mısın" does not, so normal chat never pulls anyone.
     */
    public static Optional<PartyMember> parseRequest(String line, List<String> triggerWords,
                                                     List<PartyMember> members) {
        if (line == null || triggerWords == null || members == null) return Optional.empty();
        String clean = PartyNameMatcher.normalize(
                TIMESTAMP.matcher(BRACKETS.matcher(line).replaceAll(" ")).replaceAll(" "));
        if (clean.isEmpty()) return Optional.empty();
        List<String> triggers = triggerWords.stream().filter(w -> w != null && !w.isBlank())
                .map(PartyNameMatcher::normalize).filter(w -> !w.isEmpty()).toList();
        PartyMember best = null;
        double bestScore = 0;
        for (PartyMember m : members) {
            if (m == null || !m.enabled() || m.nick() == null || m.nick().isBlank()) continue;
            String nick = PartyNameMatcher.normalize(m.nick());
            if (nick.isEmpty()) continue;
            NickAt at = findNick(clean, nick);
            if (at == null || at.score() < MIN_SIMILARITY) continue;
            if (!isTrigger(clean.substring(at.end()), triggers)) continue;
            if (at.score() > bestScore) {
                best = m;
                bestScore = at.score();
            }
        }
        return Optional.ofNullable(best);
    }

    /**
     * Why a chat line that ends like a TP request (a trigger word, or plain "tp") was not taken, or empty when the line
     * does not look like a request at all. Only for the log: it never pulls anyone.
     */
    public static Optional<String> missReason(String line, List<String> triggerWords, List<PartyMember> members) {
        if (line == null) return Optional.empty();
        String clean = PartyNameMatcher.normalize(
                TIMESTAMP.matcher(BRACKETS.matcher(line).replaceAll(" ")).replaceAll(" "));
        List<String> triggers = triggerWords == null ? List.of() : triggerWords.stream()
                .filter(w -> w != null && !w.isBlank()).map(PartyNameMatcher::normalize).filter(w -> !w.isEmpty())
                .toList();
        String word = null;
        for (String w : triggers) {
            if (clean.length() > w.length() + 2 && clean.endsWith(w)) word = w;
        }
        boolean plainTp = word == null && clean.length() > 4 && clean.endsWith("tp");
        if (word == null && !plainTp) return Optional.empty();
        if (plainTp) {
            return Optional.of("tetik kelimesi " + String.join("/", triggerWords == null ? List.of() : triggerWords)
                    + ", yazılan 'tp'");
        }
        boolean anyMember = members != null && members.stream().anyMatch(m -> m != null && m.enabled()
                && m.nick() != null && !m.nick().isBlank());
        if (!anyMember) return Optional.of("TP üye listesi boş");
        return Optional.of("yazan kişi TP üye listesinde yok, kapalı ya da ismi okunamadı");
    }

    /** Kept for callers that pass several lines: the first line holding a request. */
    public static Optional<PartyMember> matchChatTrigger(List<String> chatLines, List<String> triggerWords,
                                                         List<PartyMember> members) {
        if (chatLines == null) return Optional.empty();
        for (String l : chatLines) {
            Optional<PartyMember> m = parseRequest(l, triggerWords, members);
            if (m.isPresent()) return m;
        }
        return Optional.empty();
    }

    private record NickAt(double score, int end) {
    }

    /** Best fuzzy occurrence of {@code nick} starting within the first few characters of {@code s}. */
    private static NickAt findNick(String s, String nick) {
        NickAt best = null;
        int maxStart = Math.min(s.length() - 1, 6);
        for (int start = 0; start <= maxStart; start++) {
            for (int len = nick.length() - 1; len <= nick.length() + 1; len++) {
                if (len <= 0 || start + len > s.length()) continue;
                double score = similarity(s.substring(start, start + len), nick);
                if (best == null || score > best.score()) best = new NickAt(score, start + len);
            }
        }
        return best;
    }

    /** True when {@code rest} is exactly a trigger word, allowing one leading misread ':'. */
    private static boolean isTrigger(String rest, List<String> triggers) {
        if (triggers.contains(rest)) return true;
        return rest.length() > 1 && COLON_MISREADS.indexOf(rest.charAt(0)) >= 0 && triggers.contains(rest.substring(1));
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

    /** Effective per-member lock after a TP. */
    static long lockMs(TpConfig cfg) {
        return Math.max(cfg.cooldownMs(), TpConfig.DEFAULT_LOCK_MS);
    }

    /** Handles one chat read: only lines new since the last read are looked at. */
    public void evaluateChat(List<String> chatLines, long nowMs, ActionQueue queue) {
        TpConfig cfg = tpSupplier.get();
        if (cfg == null || !cfg.enabled() || chatLines == null) return;
        for (String line : chatTail.newLines(chatLines)) {
            Optional<PartyMember> match = parseRequest(line, cfg.triggerWords(), cfg.members());
            if (match.isEmpty()) {
                missReason(line, cfg.triggerWords(), cfg.members()).ifPresent(why ->
                        Log.info(MageTpModule.class, "Chat'te TP isteği görüldü ama çekilmedi: \"" + line + "\" ("
                                + why + ")"));
                continue;
            }
            PartyMember m = match.get();
            if (!cfg.canReach(m)) {
                Log.warn(MageTpModule.class, "TP isteği: " + m.nick() + " ama parti listesi bölgesi seçilmedi, TP atlandı");
                continue;
            }
            synchronized (lastTpMs) {
                Long last = lastTpMs.get(m.nick());
                if (last != null && nowMs - last < lockMs(cfg)) {
                    Log.info(MageTpModule.class, "TP isteği yok sayıldı (" + m.nick() + " kilitli): \"" + line + "\"");
                    continue;
                }
                if (queue.offer(tpAction("tp-" + m.nick(), 25, m, cfg, queue))) {
                    lastTpMs.put(m.nick(), nowMs);
                    Log.info(MageTpModule.class, "TP isteği: " + m.nick() + " ← \"" + line + "\"");
                }
            }
        }
    }

    /** Enqueues one TP action per enabled, reachable party member; returns the count. */
    public int pullParty(ActionQueue queue) {
        TpConfig cfg = tpSupplier.get();
        if (cfg == null) return 0;
        int count = 0;
        int i = 0;
        for (PartyMember m : cfg.members()) {
            if (!m.enabled() || !cfg.canReach(m)) continue;
            if (queue.offer(tpAction("tp-pull-" + i + "-" + m.nick(), 24, m, cfg, queue))) count++;
            i++;
        }
        return count;
    }

    private Action tpAction(String id, int priority, PartyMember m, TpConfig cfg, ActionQueue queue) {
        KeyCode tpBar = key(cfg.tpBarKey(), KeyCode.F1);
        KeyCode tpSlot = key(cfg.tpSlotKey(), KeyCode.DIGIT_8);
        KeyCode mainBar = mainBarSupplier.get();
        return new Action(id, priority, () -> {
            beforeTp.run();
            try {
                teleport(m, cfg, queue, tpBar, tpSlot, mainBar);
            } finally {
                afterTp.run();
            }
        });
    }

    private void teleport(PartyMember m, TpConfig cfg, ActionQueue queue, KeyCode tpBar, KeyCode tpSlot,
                          KeyCode mainBar) {
        {
            Optional<Point2D> target = targetOf(m, cfg);
            if (target.isEmpty()) {
                Log.warn(MageTpModule.class, m.nick() + " parti listesinde bulunamadı, TP atlandı");
                return;
            }
            input.leftClick(target.get().x(), target.get().y());
            if (cfg.partyRegion() != null) {
                pause.accept(SELECT_SETTLE_MS);
                ActionSteps.abortIfInterrupted();
                if (!selectionCheck.test(target.get())) {
                    Log.warn(MageTpModule.class, m.nick() + " seçimi doğrulanamadı (parti listesinde seçili"
                            + " görünmüyor), TP iptal");
                    return;
                }
            }
            if (mainBar != null && !tpBar.equals(mainBar)) input.tap(tpBar);
            input.tap(tpSlot);
            if (cfg.returnToMainBar() && mainBar != null && !tpBar.equals(mainBar)) input.tap(mainBar);
            Log.info(MageTpModule.class, "TP basıldı: " + m.nick() + " (" + target.get().x() + ","
                    + target.get().y() + "), büyü için " + cfg.castMs() + " ms bekleniyor");
            // Wait for the cast; potions (higher priority) may still run, farm and the rest wait.
            new ActionSteps(pause, queue, CAST_WAIT_YIELD_ABOVE).pause(cfg.castMs());
        }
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

    /**
     * Follows the chat box as a scrolling list: each read is aligned with the previous one and only the lines added
     * at the bottom are new. A line that stays on screen is never handed out again, however OCR spells it, while the
     * same text written again is a new line. The first read only learns what is already there.
     */
    static final class ChatTail {
        /** Two OCR reads of the same line are at least this similar (after normalising). */
        static final double SAME_LINE = 0.75;
        private List<String> previous;

        synchronized void reset() {
            previous = null;
        }

        synchronized List<String> newLines(List<String> lines) {
            List<String> cur = new ArrayList<>();
            for (String l : lines) {
                if (l != null && !PartyNameMatcher.normalize(l).isEmpty()) cur.add(l);
            }
            List<String> prev = previous;
            previous = cur;
            if (prev == null) return List.of();
            int overlap = overlap(prev, cur);
            if (overlap > 0) return List.copyOf(cur.subList(overlap, cur.size()));
            // No alignment (OCR split or merged lines, or a big jump): only lines unlike anything seen last time.
            List<String> out = new ArrayList<>();
            for (String l : cur) {
                boolean seen = false;
                for (String p : prev) {
                    if (same(l, p)) {
                        seen = true;
                        break;
                    }
                }
                if (!seen) out.add(l);
            }
            return out;
        }

        /** Largest k such that the last k previous lines match the first k current lines, in order. */
        private static int overlap(List<String> prev, List<String> cur) {
            for (int k = Math.min(prev.size(), cur.size()); k > 0; k--) {
                boolean ok = true;
                for (int i = 0; i < k && ok; i++) ok = same(prev.get(prev.size() - k + i), cur.get(i));
                if (ok) return k;
            }
            return 0;
        }

        private static boolean same(String a, String b) {
            return similarity(PartyNameMatcher.normalize(a), PartyNameMatcher.normalize(b)) >= SAME_LINE;
        }
    }
}
