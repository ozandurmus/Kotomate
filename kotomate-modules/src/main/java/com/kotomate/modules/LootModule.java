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

    /** What the screen shows, in screen coordinates. */
    public interface Eyes {
        /** Whether chest pictures and the slot picture are learned. */
        boolean ready();

        /** Centre of a chest seen now, or null. */
        Point2D findChest();

        /** Slots of the loot window opened near {@code near}, top to bottom; empty when there is no window. */
        List<SlotView> slots(Point2D near);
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
    private volatile boolean busy;
    private long busySince;
    private Long lastCheck;

    public LootModule(InputProvider input, Supplier<LootConfig> config, Eyes eyes, LongConsumer pause) {
        if (input == null) throw new IllegalArgumentException("input must not be null");
        if (config == null) throw new IllegalArgumentException("config must not be null");
        if (eyes == null) throw new IllegalArgumentException("eyes must not be null");
        this.input = input;
        this.config = config;
        this.eyes = eyes;
        this.pause = pause != null ? pause : RepairSwapModule::sleep;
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
        if (cfg == null || !cfg.enabled() || !eyes.ready()) return;
        long now = snapshot.timestampMs();
        if (busy) {
            if (now - busySince < STUCK_MS) return;
            busy = false;
        }
        if (lastCheck != null && now - lastCheck < cfg.checkMs()) return;
        lastCheck = now;
        Point2D chest = eyes.findChest();
        if (chest == null || blocked(chest, clock.getAsLong())) return;
        busy = true;
        busySince = now;
        if (!queue.offer(new Action("loot", PRIORITY, () -> run(cfg, chest, new ActionSteps(pause, queue, PRIORITY))))) {
            busy = false;
        }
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

    private void run(LootConfig cfg, Point2D chest, ActionSteps steps) {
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
            busy = false;
        }
    }

    private List<SlotView> waitForWindow(LootConfig cfg, Point2D chest, ActionSteps steps) {
        long waited = 0;
        while (true) {
            steps.pause(OPEN_POLL_MS);
            waited += OPEN_POLL_MS;
            List<SlotView> s = eyes.slots(chest);
            if (!s.isEmpty() || waited >= cfg.openWaitMs()) return s;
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
