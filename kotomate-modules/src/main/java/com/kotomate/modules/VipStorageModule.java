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
 * Empties the inventory into VIP storage. Auto mode dumps when the check slot no longer looks like the learned
 * empty-slot sample (snapshot value {@link #PROBE}, published only while the inventory is open); with a closed
 * inventory it opens it for a check every {@link #CLOSED_CHECK_MS}. Timer mode dumps every interval. A dump makes
 * sure the inventory is open (aborting if it cannot), opens the VIP window, right-clicks every non-protected slot
 * that is not empty and closes the window. It is one queued action whose steps can be aborted (F12) and let
 * higher-priority actions such as potions run in between.
 */
public final class VipStorageModule implements AutomationModule {
    /** Snapshot value name: similarity (0..1) of the check slot to the empty-slot sample. */
    public static final String PROBE = "vip.empty";
    static final int PRIORITY = 15;
    static final long AUTO_MIN_GAP_MS = 30_000;
    static final long CLOSED_CHECK_MS = 60_000;

    private final InputProvider input;
    private final Supplier<VipConfig> config;
    private final Supplier<CapturedFrame> grab;
    private final Supplier<CapturedFrame> emptySample;
    private final LongConsumer pause;
    private final InventoryGate gate;
    private final AtomicInteger dumps = new AtomicInteger();
    private final AtomicInteger deposited = new AtomicInteger();
    private final AtomicInteger aborted = new AtomicInteger();
    private Long lastDumpMs;
    private Long lastClosedCheckMs;
    private Long timerStartMs;

    /**
     * @param grab        fresh screen capture taken inside the dump (to skip empty slots); may return null
     * @param emptySample learned empty-slot image; null disables empty-slot skipping and auto mode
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

    @Override
    public String name() {
        return "VipStorageModule";
    }

    @Override
    public void evaluate(Snapshot snapshot, ActionQueue queue) {
        if (snapshot == null) throw new IllegalArgumentException("snapshot must not be null");
        if (queue == null) throw new IllegalArgumentException("queue must not be null");
        VipConfig cfg = config.get();
        if (cfg == null || !cfg.enabled() || !ready(cfg)) {
            timerStartMs = null;
            return;
        }
        long now = snapshot.timestampMs();
        if (cfg.timerMode()) {
            if (timerStartMs == null) timerStartMs = now;
            long since = lastDumpMs != null ? lastDumpMs : timerStartMs;
            if (now - since >= cfg.intervalMs() && queue.offer(dumpAction(cfg, queue, false))) lastDumpMs = now;
            return;
        }
        if (lastDumpMs != null && now - lastDumpMs < AUTO_MIN_GAP_MS) return;
        var sim = snapshot.bar(PROBE);
        if (sim.isPresent()) {
            if (sim.getAsDouble() < cfg.emptySimilarity() && queue.offer(dumpAction(cfg, queue, false))) {
                lastDumpMs = now;
            }
            return;
        }
        // Inventory closed: open it now and then and let the dump decide from the check slot.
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

    public static boolean ready(VipConfig cfg) {
        return cfg.gridCalibrated() && cfg.vipButton() != null;
    }

    public int dumpCount() {
        return dumps.get();
    }

    public int depositedCount() {
        return deposited.get();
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
        if (onlyIfFull && !checkSlotFull(cfg)) {
            if (opened == InventoryGate.Opened.BY_US) input.tap(KeyCode.I);
            return;
        }
        Point2D b = cfg.vipButton();
        input.leftClick(b.x(), b.y());
        if (cfg.doubleClickButton()) input.leftClick(b.x(), b.y());
        gate.parkCursor(input); // the button's tooltip would cover slots read just below
        steps.pause(Math.max(600, cfg.stepDelayMs() * 2));
        List<Integer> slots = slotsToDeposit(cfg, grab.get(), emptySample.get());
        int done = 0;
        try {
            for (int n : slots) {
                Point2D c = cfg.slotCenter(n, true);
                input.rightClick(c.x(), c.y());
                done++;
                steps.pause(cfg.stepDelayMs());
                if (cfg.enterAfterEach()) {
                    input.tap(KeyCode.ENTER);
                    steps.pause(cfg.stepDelayMs());
                }
            }
            gate.parkCursor(input);
        } finally {
            deposited.addAndGet(done);
            // After F12 / stop nothing more is sent; the user takes over.
            if (cfg.closeWithEsc() && !Thread.currentThread().isInterrupted()) input.tap(KeyCode.ESCAPE);
        }
        dumps.incrementAndGet();
    }

    private boolean checkSlotFull(VipConfig cfg) {
        CapturedFrame frame = grab.get();
        CapturedFrame empty = emptySample.get();
        if (frame == null || empty == null) return false;
        Point2D c = cfg.slotCenter(cfg.checkSlot(), false);
        return c != null && SlotProbe.similarity(frame, c.x(), c.y(), empty) < cfg.emptySimilarity();
    }

    /**
     * Slots (1..28) to right-click: every non-protected slot, minus those that look empty on {@code frame}
     * (VIP-open layout) when both a frame and an empty sample are available.
     */
    public static List<Integer> slotsToDeposit(VipConfig cfg, CapturedFrame frame, CapturedFrame empty) {
        List<Integer> out = new ArrayList<>();
        for (int n = 1; n <= VipConfig.SLOTS; n++) {
            if (cfg.isProtected(n)) continue;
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
