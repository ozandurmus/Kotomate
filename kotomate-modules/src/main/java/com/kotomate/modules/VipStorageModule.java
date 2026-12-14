package com.kotomate.modules;

import com.kotomate.core.action.Action;
import com.kotomate.core.action.ActionQueue;
import com.kotomate.core.action.ActionSteps;
import com.kotomate.core.config.ProfileConfig.Point2D;
import com.kotomate.core.config.ProfileConfig.VipConfig;
import com.kotomate.core.snapshot.Snapshot;
import com.kotomate.input.InputProvider;
import com.kotomate.input.KeyCode;
import com.kotomate.vision.CapturedFrame;
import com.kotomate.vision.SlotProbe;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.LongConsumer;
import java.util.function.Supplier;

/**
 * Empties the ticked inventory slots into VIP storage. The bag counts as full once every ticked slot looks
 * non-empty compared with the learned empty-slot sample (snapshot value {@link #PROBE}: the fraction of ticked slots
 * that are full, published only while the inventory is open); with a closed inventory it opens it for a check every
 * {@link #CLOSED_CHECK_MS} and closes it again when it opened it and the bag is not full. A dump makes sure the
 * inventory is open (aborting if it cannot), opens the VIP window and right-clicks every ticked slot that is not
 * empty, then checks on a fresh capture that the slot is empty now (up to {@link #RETRIES} more right-clicks, else it
 * counts as failed). Unticked slots are never touched. It is one queued action whose steps can be aborted (F12) and
 * let higher-priority actions such as potions run in between.
 */
public final class VipStorageModule implements AutomationModule {
    /** Snapshot value name: fraction (0..1) of the ticked slots that look full (1 = bag full). */
    public static final String PROBE = "vip.full";
    static final int PRIORITY = 15;
    static final long AUTO_MIN_GAP_MS = 30_000;
    static final long CLOSED_CHECK_MS = 60_000;
    /** Extra right-clicks on a slot that still looks full after the first one. */
    static final int RETRIES = 2;

    private final InputProvider input;
    private final Supplier<VipConfig> config;
    private final Supplier<CapturedFrame> grab;
    private final Supplier<CapturedFrame> emptySample;
    private final LongConsumer pause;
    private final InventoryGate gate;
    private final AtomicInteger dumps = new AtomicInteger();
    private final AtomicInteger deposited = new AtomicInteger();
    private final AtomicInteger failed = new AtomicInteger();
    private final AtomicInteger aborted = new AtomicInteger();
    private volatile Supplier<Point2D> park = () -> null;
    private Long lastDumpMs;
    private Long lastClosedCheckMs;

    /**
     * @param grab        fresh screen capture taken inside the dump (to skip empty slots and verify); may return null
     * @param emptySample learned empty-slot image; null disables empty-slot skipping, verification and auto mode
     */
    public VipStorageModule(InputProvider input, Supplier<VipConfig> config, Supplier<CapturedFrame> grab,
                            Supplier<CapturedFrame> emptySample, LongConsumer pause) {
        this(input, config, grab, emptySample, pause, InventoryGate.UNKNOWN);
    }

    public VipStorageModule(InputProvider input, Supplier<VipConfig> config, Supplier<CapturedFrame> grab,
                            Supplier<CapturedFrame> emptySample, LongConsumer pause, InventoryGate gate) {
        if (input == null) throw new IllegalArgumentException("input must not be null");
        if (config == null) throw new IllegalArgumentException("config must not be null");
        this.input = input;
        this.config = config;
        this.grab = grab != null ? grab : () -> null;
        this.emptySample = emptySample != null ? emptySample : () -> null;
        this.pause = pause != null ? pause : RepairSwapModule::sleep;
        this.gate = gate != null ? gate : InventoryGate.UNKNOWN;
    }

    /**
     * Where the mouse rests after each right-click so it does not cover a slot (or show a tooltip) when the slot is
     * checked; null or a spot on the grid: just below the grid.
     */
    public void setMousePark(Supplier<Point2D> park) {
        this.park = park != null ? park : () -> null;
    }

    @Override
    public String name() {
        return "VipStorageModule";
    }

    @Override
    public void evaluate(Snapshot snapshot, ActionQueue queue) {
        if (snapshot == null) throw new IllegalArgumentException("snapshot must not be null");
        if (queue == null) throw new IllegalArgumentException("queue must not be null");
        VipConfig cfg = config.get();
        if (cfg == null || !cfg.enabled() || !ready(cfg)) return;
        long now = snapshot.timestampMs();
        if (lastDumpMs != null && now - lastDumpMs < AUTO_MIN_GAP_MS) return;
        var full = snapshot.bar(PROBE);
        if (full.isPresent()) {
            if (full.getAsDouble() >= 1.0 - 1e-9 && queue.offer(dumpAction(cfg, queue, false))) lastDumpMs = now;
            return;
        }
        // Inventory closed: open it now and then and let the dump decide from the ticked slots.
        if (!gate.known() || emptySample.get() == null) return;
        if (lastClosedCheckMs != null && now - lastClosedCheckMs < CLOSED_CHECK_MS) return;
        if (queue.offer(dumpAction(cfg, queue, true))) lastClosedCheckMs = now;
    }

    /** Queues one dump right away (manual button). Returns false when not calibrated or the queue is full. */
    public boolean dumpNow(ActionQueue queue) {
        VipConfig cfg = config.get();
        if (cfg == null || !ready(cfg)) return false;
        return queue.offer(dumpAction(cfg, queue, false));
    }

    /** Grid, VIP button and at least one ticked slot. */
    public static boolean ready(VipConfig cfg) {
        return cfg.gridCalibrated() && cfg.vipButton() != null && !cfg.transferSlots().isEmpty();
    }

    public int dumpCount() {
        return dumps.get();
    }

    /** Slots emptied into the VIP storage (verified when an empty sample exists). */
    public int depositedCount() {
        return deposited.get();
    }

    /** Slots that still looked full after every retry. */
    public int failedCount() {
        return failed.get();
    }

    /** Dumps skipped because the inventory could not be opened. */
    public int abortedCount() {
        return aborted.get();
    }

    private Action dumpAction(VipConfig cfg, ActionQueue queue, boolean onlyIfFull) {
        return new Action("vip-dump", PRIORITY, () -> dump(cfg, new ActionSteps(pause, queue, PRIORITY), onlyIfFull));
    }

    private void dump(VipConfig cfg, ActionSteps steps, boolean onlyIfFull) {
        InventoryGate.Opened opened = gate.ensureOpen(input, steps);
        if (opened == InventoryGate.Opened.FAILED) {
            aborted.incrementAndGet();
            return;
        }
        CapturedFrame empty = emptySample.get();
        if (onlyIfFull) {
            CapturedFrame frame = grab.get();
            if (frame == null || empty == null
                    || fullCount(cfg, frame, empty, false) < cfg.transferSlots().size()) {
                if (opened == InventoryGate.Opened.BY_US) input.tap(KeyCode.I);
                return;
            }
        }
        Point2D b = cfg.vipButton();
        input.leftClick(b.x(), b.y());
        if (cfg.doubleClickButton()) input.leftClick(b.x(), b.y());
        steps.pause(Math.max(600, cfg.stepDelayMs() * 2));
        List<Integer> slots = slotsToDeposit(cfg, grab.get(), empty);
        try {
            for (int n : slots) {
                Point2D c = cfg.slotCenter(n, true);
                boolean emptied = false;
                for (int attempt = 0; attempt <= RETRIES && !emptied; attempt++) {
                    input.rightClick(c.x(), c.y());
                    parkMouse(cfg);
                    steps.pause(cfg.stepDelayMs());
                    if (cfg.enterAfterEach()) {
                        input.tap(KeyCode.ENTER);
                        steps.pause(cfg.stepDelayMs());
                    }
                    emptied = looksEmpty(cfg, n, empty);
                }
                if (emptied) deposited.incrementAndGet();
                else failed.incrementAndGet();
            }
        } finally {
            // After F12 / stop nothing more is sent; the user takes over.
            if (cfg.closeWithEsc() && !Thread.currentThread().isInterrupted()) input.tap(KeyCode.ESCAPE);
        }
        dumps.incrementAndGet();
    }

    /** Slot {@code n} (VIP-open layout) matches the empty sample on a fresh capture; true when it cannot be checked. */
    private boolean looksEmpty(VipConfig cfg, int n, CapturedFrame empty) {
        if (empty == null) return true;
        CapturedFrame frame = grab.get();
        if (frame == null) return true;
        Point2D c = cfg.slotCenter(n, true);
        return SlotProbe.similarity(frame, c.x(), c.y(), empty) >= cfg.emptySimilarity();
    }

    private void parkMouse(VipConfig cfg) {
        Point2D p = park.get();
        if (p == null || onGrid(cfg, p)) {
            Point2D last = cfg.slotCenter(VipConfig.SLOTS, true);
            p = new Point2D(last.x(), (int) Math.round(last.y() + cfg.spacingY() * 1.5));
        }
        input.moveMouse(p.x(), p.y());
    }

    private static boolean onGrid(VipConfig cfg, Point2D p) {
        for (boolean vip : new boolean[]{false, true}) {
            Point2D first = cfg.slotCenter(1, vip);
            Point2D last = cfg.slotCenter(VipConfig.SLOTS, vip);
            double hx = cfg.spacingX() / 2;
            double hy = cfg.spacingY() / 2;
            if (p.x() >= first.x() - hx && p.x() <= last.x() + hx && p.y() >= first.y() - hy
                    && p.y() <= last.y() + hy) {
                return true;
            }
        }
        return false;
    }

    /** Ticked slots that do not look like the empty sample on {@code frame}; 0 without a frame or sample. */
    public static int fullCount(VipConfig cfg, CapturedFrame frame, CapturedFrame empty, boolean vipOpen) {
        if (frame == null || empty == null || !cfg.gridCalibrated()) return 0;
        int full = 0;
        for (int n : cfg.transferSlots()) {
            Point2D c = cfg.slotCenter(n, vipOpen);
            if (SlotProbe.similarity(frame, c.x(), c.y(), empty) < cfg.emptySimilarity()) full++;
        }
        return full;
    }

    /**
     * Ticked slots (1..28) to right-click, minus those that look empty on {@code frame} (VIP-open layout) when both
     * a frame and an empty sample are available. Unticked slots are never returned.
     */
    public static List<Integer> slotsToDeposit(VipConfig cfg, CapturedFrame frame, CapturedFrame empty) {
        List<Integer> out = new ArrayList<>();
        for (int n : cfg.transferSlots()) {
            Point2D c = cfg.slotCenter(n, true);
            if (c == null) continue;
            if (frame != null && empty != null
                    && SlotProbe.similarity(frame, c.x(), c.y(), empty) >= cfg.emptySimilarity()) {
                continue;
            }
            out.add(n);
        }
        return out;
    }
}
