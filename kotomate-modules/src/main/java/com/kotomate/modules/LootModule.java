package com.kotomate.modules;

import com.kotomate.core.action.Action;
import com.kotomate.core.action.ActionQueue;
import com.kotomate.core.action.ActionSteps;
import com.kotomate.core.config.LootConfig;
import com.kotomate.core.config.ProfileConfig.Point2D;
import com.kotomate.core.logging.Log;
import com.kotomate.core.snapshot.Snapshot;
import com.kotomate.input.InputProvider;
import com.kotomate.input.KeyCode;
import com.kotomate.vision.CapturedFrame;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.LongConsumer;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * Auto loot. Every {@code checkMs} the screen is searched for the chest a dead mob leaves; when one is seen it is
 * clicked (one queued action, above the farm turns so it runs between them, below potions which still run during
 * its waits). The loot window that opens is read: every slot that is not empty is left-clicked, top to bottom, and
 * the window is read again after each click until no item is left (a slot that keeps its item after two clicks,
 * e.g. with a full bag, is left). A chest that did not open, or gave nothing, is not clicked again at that spot for
 * {@code blockMs}, so an empty chest, or another player's, does not hold the farm up.
 * <p>
 * Kill: the selected target's red HP bar disappearing. For {@link #KILL_WINDOW_MS} after a kill the screen is
 * searched more often. Learning mode: in that window a weaker match ({@code learnThreshold}) is clicked too; when
 * the loot window opens and the match was not already strong, the chest picture there is learned. The screen is
 * also saved at {@link #RECORD_AT_MS} after each kill so the chest pictures can be checked by hand.
 */
public final class LootModule implements AutomationModule {
    public static final int PRIORITY = 12;
    /** A chest within this many pixels of a blocked spot is the same chest. */
    static final int BLOCK_RADIUS = 50;
    /** How often the window is looked for while it opens. */
    static final long OPEN_POLL_MS = 150;
    /** Clicks on one slot before it is given up. */
    static final int SLOT_TRIES = 2;
    /** A loot action that never reported back frees the module after this long. */
    static final long STUCK_MS = 20_000;
    /** After a kill the chest is searched for this long at the fast rate (and, learning, with the low threshold). */
    public static final long KILL_WINDOW_MS = 6_000;
    /** Two searches must see the chest within this many pixels of each other (a chest does not jump around). */
    static final int CONFIRM_PX = 25;
    /** ... and this close in time. */
    static final long CONFIRM_MS = 2_500;
    /** Search interval inside the kill window. */
    static final long KILL_CHECK_MS = 300;
    /** Learning mode saves the screen this long after each kill. */
    static final long[] RECORD_AT_MS = {800, 1_800};
    /** A chest that opened with a match at or above this is not learned again (already known). */
    public static final double KNOWN_MATCH = 0.90;

    /** What the screen shows, in screen coordinates. */
    public interface Eyes {
        /** Whether chest pictures and the slot picture are learned. */
        boolean ready();

        /** Best chest-like spot seen now (its score may be low), or null. */
        Candidate bestChest();

        /** Slots of the loot window opened near {@code near}, top to bottom; empty when there is no window. */
        List<SlotView> slots(Point2D near);

        /** True / false: a target with HP is selected; null: cannot tell (no target region). */
        default Boolean targetAlive() {
            return null;
        }

        /** Learning: keep the picture at this candidate as a new chest picture. */
        default void learn(Candidate c) {
        }

        /** Learning: save the search area now for checking by hand, under this name. */
        default void record(String name) {
        }
    }

    /**
     * A chest-like spot: screen centre, similarity, and the screen cut out where the picture matched, taken when it
     * was seen (the character may walk before the window opens); null when not cut.
     */
    public record Candidate(Point2D at, double score, CapturedFrame picture) {
    }

    /** One slot of the loot window: its centre on the screen and whether it holds nothing. */
    public record SlotView(Point2D center, boolean empty) {
    }

    private record Block(Point2D at, long until) {
    }

    private final InputProvider input;
    private final Supplier<LootConfig> config;
    private final Eyes eyes;
    private final LongConsumer pause;
    private volatile LongSupplier clock = System::currentTimeMillis;
    private final List<Block> blocks = new ArrayList<>();
    private final AtomicInteger opened = new AtomicInteger();
    private final AtomicInteger picked = new AtomicInteger();
    private final AtomicInteger missed = new AtomicInteger();
    private final AtomicInteger learned = new AtomicInteger();
    private final AtomicInteger kills = new AtomicInteger();
    private Boolean lastAlive;
    private Candidate lastSeen;
    private long lastSeenAt;
    private Long killAt;
    private int recorded;
    private volatile boolean busy;
    private long busySince;
    private Long lastCheck;
    /** Runs a chest search; inline by default, the app runs it on its own thread so the main loop never waits. */
    private volatile java.util.function.Consumer<Runnable> scanner = Runnable::run;
    private volatile boolean scanning;
    /** A search started before the last loot ended may show the chest just looted: it is dropped. */
    private volatile long lootEndedAt = Long.MIN_VALUE;
    private final java.util.concurrent.atomic.AtomicReference<Scan> found = new java.util.concurrent.atomic.AtomicReference<>();

    private record Scan(Candidate candidate, long at) {
    }

    public LootModule(InputProvider input, Supplier<LootConfig> config, Eyes eyes, LongConsumer pause) {
        if (input == null) throw new IllegalArgumentException("input must not be null");
        if (config == null) throw new IllegalArgumentException("config must not be null");
        if (eyes == null) throw new IllegalArgumentException("eyes must not be null");
        this.input = input;
        this.config = config;
        this.eyes = eyes;
        this.pause = pause != null ? pause : RepairSwapModule::sleep;
    }

    /**
     * Where chest searches run (one at a time). A search takes a few hundred ms; on its own thread the main loop
     * (potions, combo) never waits for it, and its result is used on the next evaluation.
     */
    public void setScanner(java.util.function.Consumer<Runnable> scanner) {
        this.scanner = scanner != null ? scanner : Runnable::run;
    }

    /** For tests: the time used for the blocked spots inside the action. */
    public void setClock(LongSupplier clock) {
        this.clock = clock != null ? clock : System::currentTimeMillis;
    }

    @Override
    public String name() {
        return "LootModule";
    }

    @Override
    public void evaluate(Snapshot snapshot, ActionQueue queue) {
        if (snapshot == null) throw new IllegalArgumentException("snapshot must not be null");
        if (queue == null) throw new IllegalArgumentException("queue must not be null");
        LootConfig cfg = config.get();
        if (cfg == null || !cfg.enabled()) return;
        long now = snapshot.timestampMs();
        Boolean alive = eyes.targetAlive();
        if (alive != null) {
            if (Boolean.TRUE.equals(lastAlive) && !alive) {
                killAt = now;
                recorded = 0;
                kills.incrementAndGet();
            }
            lastAlive = alive;
        }
        boolean inKill = killAt != null && now - killAt <= KILL_WINDOW_MS;
        // When kills can be seen (target region set), chests are looked for only right after one: between kills
        // there is nothing new to loot, and every search is a chance to click something that only looks alike.
        boolean searchNow = alive == null || inKill;
        if (cfg.learn() && killAt != null) {
            while (recorded < RECORD_AT_MS.length && now - killAt >= RECORD_AT_MS[recorded]) {
                eyes.record("kill-" + killAt + "-" + RECORD_AT_MS[recorded]);
                recorded++;
            }
        }
        if (!eyes.ready()) return;
        if (busy) {
            if (now - busySince < STUCK_MS) return;
            busy = false;
        }
        long every = inKill ? Math.min(cfg.checkMs(), KILL_CHECK_MS) : cfg.checkMs();
        if (!searchNow) {
            lastSeen = null;
            found.set(null);
            return;
        }
        if (!scanning && (lastCheck == null || now - lastCheck >= every)) {
            lastCheck = now;
            scanning = true;
            long at = clock.getAsLong();
            try {
                scanner.accept(() -> {
                    try {
                        found.set(new Scan(eyes.bestChest(), at));
                    } catch (RuntimeException e) {
                        Log.warn("Loot", "sandık araması hata verdi: " + e.getMessage());
                    } finally {
                        scanning = false;
                    }
                });
            } catch (RuntimeException e) {
                scanning = false;
            }
        }
        Scan scan = found.getAndSet(null);
        if (scan == null || scan.candidate() == null || scan.at() < lootEndedAt) return;
        Candidate c = scan.candidate();
        double threshold = cfg.learn() && inKill ? Math.min(cfg.chestThreshold(), cfg.learnThreshold())
                : cfg.chestThreshold();
        if (c.score() < threshold || blocked(c.at(), clock.getAsLong())) return;
        // Seen twice at the same spot: a chance look-alike in one frame is not clicked.
        Candidate prev = lastSeen;
        long prevAt = lastSeenAt;
        lastSeen = c;
        lastSeenAt = scan.at();
        if (prev == null || scan.at() - prevAt > CONFIRM_MS
                || Math.hypot(prev.at().x() - c.at().x(), prev.at().y() - c.at().y()) > CONFIRM_PX) {
            return;
        }
        lastSeen = null;
        Log.info("Loot", String.format("sandık görüldü %d,%d (benzerlik %%%d)", c.at().x(), c.at().y(),
                Math.round(c.score() * 100)));
        busy = true;
        busySince = now;
        if (!queue.offer(new Action("loot", PRIORITY, () -> run(cfg, c, new ActionSteps(pause, queue, PRIORITY))))) {
            busy = false;
        }
    }

    /** Chest pictures learned in learning mode. */
    public int learnedCount() {
        return learned.get();
    }

    /** Kills seen (target HP bar gone). */
    public int killCount() {
        return kills.get();
    }

    /** Chests whose loot window opened. */
    public int openedCount() {
        return opened.get();
    }

    /** Items picked from loot windows. */
    public int pickedCount() {
        return picked.get();
    }

    /** Chests clicked that did not open. */
    public int missedCount() {
        return missed.get();
    }

    private synchronized boolean blocked(Point2D p, long now) {
        blocks.removeIf(b -> b.until() <= now);
        for (Block b : blocks) {
            if (Math.hypot(b.at().x() - p.x(), b.at().y() - p.y()) <= BLOCK_RADIUS) return true;
        }
        return false;
    }

    private synchronized void block(Point2D p, long ms) {
        if (ms > 0) blocks.add(new Block(p, clock.getAsLong() + ms));
    }

    private void run(LootConfig cfg, Candidate cand, ActionSteps steps) {
        Point2D chest = cand.at();
        try {
            GameClick.left(input, chest.x(), chest.y(), pause);
            List<SlotView> slots = waitForWindow(cfg, chest, steps);
            if (slots.isEmpty()) {
                missed.incrementAndGet();
                block(chest, cfg.blockMs());
                Log.info("Loot", "sandık açılmadı " + chest.x() + "," + chest.y());
                return;
            }
            opened.incrementAndGet();
            if (cfg.learn() && cand.score() < KNOWN_MATCH) {
                eyes.learn(cand);
                learned.incrementAndGet();
                Log.info("Loot", String.format("yeni sandık görüntüsü öğrenildi (benzerlik %%%d)",
                        Math.round(cand.score() * 100)));
            }
            int got = 0;
            Map<Integer, Integer> tries = new HashMap<>();
            for (int round = 0; round < 3 * slots.size() + 2; round++) {
                int idx = firstFull(slots, tries);
                if (idx < 0) break;
                tries.merge(idx, 1, Integer::sum);
                int fullBefore = fullCount(slots);
                Point2D c = slots.get(idx).center();
                GameClick.left(input, c.x(), c.y(), pause);
                steps.pause(cfg.clickDelayMs());
                slots = eyes.slots(chest);
                if (slots.isEmpty()) {
                    got++; // the window closed after the last item was taken
                    break;
                }
                if (fullCount(slots) < fullBefore) got += fullBefore - fullCount(slots);
            }
            picked.addAndGet(got);
            if (got == 0) block(chest, cfg.blockMs());
            Log.info("Loot", "sandık açıldı, alınan item: " + got);
            if (cfg.closeWithEsc() && !Thread.currentThread().isInterrupted() && !eyes.slots(chest).isEmpty()) {
                input.tap(KeyCode.ESCAPE);
            }
        } finally {
            lootEndedAt = clock.getAsLong();
            busy = false;
        }
    }

    private List<SlotView> waitForWindow(LootConfig cfg, Point2D chest, ActionSteps steps) {
        // Counted both in poll steps and in real time: reading the window takes time too, so a chest that does not
        // open costs at most openWaitMs, not openWaitMs plus every read.
        long waited = 0;
        long start = System.nanoTime();
        while (true) {
            steps.pause(OPEN_POLL_MS);
            waited += OPEN_POLL_MS;
            List<SlotView> s = eyes.slots(chest);
            long real = (System.nanoTime() - start) / 1_000_000L;
            if (!s.isEmpty() || waited >= cfg.openWaitMs() || real >= cfg.openWaitMs()) return s;
        }
    }

    private static int firstFull(List<SlotView> slots, Map<Integer, Integer> tries) {
        for (int i = 0; i < slots.size(); i++) {
            if (!slots.get(i).empty() && tries.getOrDefault(i, 0) < SLOT_TRIES) return i;
        }
        return -1;
    }

    private static int fullCount(List<SlotView> slots) {
        int n = 0;
        for (SlotView s : slots) if (!s.empty()) n++;
        return n;
    }
}
