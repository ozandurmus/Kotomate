package com.kotomate.modules;

import com.kotomate.core.action.Action;
import com.kotomate.core.action.ActionQueue;
import com.kotomate.core.action.ActionSteps;
import com.kotomate.core.config.ProfileConfig.Point2D;
import com.kotomate.core.config.ProfileConfig.RepairConfig;
import com.kotomate.core.snapshot.Snapshot;
import com.kotomate.input.InputProvider;
import com.kotomate.input.KeyCode;
import com.kotomate.vision.CapturedFrame;
import com.kotomate.vision.SlotProbe;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.LongConsumer;
import java.util.function.Supplier;

/**
 * Watches the red-tint ratio around the equipped weapon (snapshot value {@link #PROBE}, published only while the
 * inventory is open). When it reaches the broken threshold it presses the repair hammer once; if the weapon is
 * still broken after the cooldown it equips the next backup item that is not broken itself (right-click in the
 * inventory). With an inventory anchor and "open inventory if needed" on, a closed inventory is opened for a
 * check every {@link #CLOSED_CHECK_MS} and restored afterwards. Each cycle is one queued action with abortable,
 * potion-yielding steps.
 */
public final class RepairSwapModule implements AutomationModule {
    /** Snapshot value name carrying the red ratio (0..1) measured around the weapon slot. */
    public static final String PROBE = "repair.red";
    /** Snapshot value name: 1 when the inventory anchor matches, 0 when not (absent without an anchor). */
    public static final String INVENTORY_PROBE = "inv.open";
    static final int PRIORITY = 18;
    static final long CLOSED_CHECK_MS = 30_000;
    static final long EQUIP_STEP_MS = 350;

    private final InputProvider input;
    private final Supplier<RepairConfig> config;
    private final Supplier<KeyCode> mainBar;
    private final LongConsumer pause;
    private final InventoryGate gate;
    private final AtomicInteger swapIndex = new AtomicInteger();
    private final AtomicInteger repairs = new AtomicInteger();
    private final AtomicInteger swaps = new AtomicInteger();
    private volatile Long lastActionMs;
    private volatile Long lastClosedCheckMs;
    private volatile boolean hammerTried;

    public RepairSwapModule(InputProvider input, Supplier<RepairConfig> config, Supplier<KeyCode> mainBar,
                            LongConsumer pause) {
        this(input, config, mainBar, pause, InventoryGate.UNKNOWN);
    }

    public RepairSwapModule(InputProvider input, Supplier<RepairConfig> config, Supplier<KeyCode> mainBar,
                            LongConsumer pause, InventoryGate gate) {
        if (input == null) throw new IllegalArgumentException("input must not be null");
        if (config == null) throw new IllegalArgumentException("config must not be null");
        this.input = input;
        this.config = config;
        this.mainBar = mainBar != null ? mainBar : () -> null;
        this.pause = pause != null ? pause : RepairSwapModule::sleep;
        this.gate = gate != null ? gate : InventoryGate.UNKNOWN;
    }

    @Override
    public String name() {
        return "RepairSwapModule";
    }

    @Override
    public void evaluate(Snapshot snapshot, ActionQueue queue) {
        if (snapshot == null) throw new IllegalArgumentException("snapshot must not be null");
        if (queue == null) throw new IllegalArgumentException("queue must not be null");
        RepairConfig cfg = config.get();
        if (cfg == null || !cfg.enabled() || cfg.weaponSlot() == null) return;
        long now = snapshot.timestampMs();
        var red = snapshot.bar(PROBE);
        if (red.isPresent()) {
            if (red.getAsDouble() < cfg.brokenThreshold()) {
                hammerTried = false;
                return;
            }
            if (lastActionMs != null && now - lastActionMs < cfg.cooldownMs()) return;
            if (queue.offer(cycle(cfg, queue, red.getAsDouble()))) lastActionMs = now;
            return;
        }
        // No reading: the inventory is closed. Open it now and then for a check, if allowed.
        if (!gate.known() || !cfg.toggleInventory()) return;
        if (lastClosedCheckMs != null && now - lastClosedCheckMs < CLOSED_CHECK_MS) return;
        if (lastActionMs != null && now - lastActionMs < cfg.cooldownMs()) return;
        if (queue.offer(cycle(cfg, queue, null))) {
            lastClosedCheckMs = now;
            lastActionMs = now;
        }
    }

    private Action cycle(RepairConfig cfg, ActionQueue queue, Double observed) {
        return new Action("repair-cycle", PRIORITY, () -> {
            ActionSteps steps = new ActionSteps(pause, queue, PRIORITY);
            InventoryGate.Opened opened = openIfAllowed(cfg, steps);
            if (opened == InventoryGate.Opened.FAILED) return;
            try {
                CapturedFrame frame = gate.grab().get();
                Double measured = frame != null
                        ? SlotProbe.redRatio(frame, cfg.weaponSlot().x(), cfg.weaponSlot().y(), cfg.probeSize())
                        : observed;
                if (measured == null || measured < cfg.brokenThreshold()) {
                    hammerTried = false;
                    return;
                }
                boolean canSwap = cfg.swapEnabled() && !cfg.swapItems().isEmpty();
                Point2D backup = canSwap && (hammerTried || !cfg.useHammer()) ? healthyBackup(cfg, frame) : null;
                if (backup != null) {
                    input.rightClick(backup.x(), backup.y());
                    gate.parkCursor(input);
                    steps.pause(EQUIP_STEP_MS);
                    swaps.incrementAndGet();
                } else if (cfg.useHammer()) {
                    pressHammer(cfg);
                    repairs.incrementAndGet();
                    hammerTried = true;
                }
            } finally {
                if (opened == InventoryGate.Opened.BY_US) closeInventory(steps);
            }
        });
    }

    /**
     * Next backup (round robin) that does not look broken on {@code frame}; without a frame the next one in
     * order. Null when every backup is broken.
     */
    Point2D healthyBackup(RepairConfig cfg, CapturedFrame frame) {
        List<Point2D> items = cfg.swapItems();
        for (int i = 0; i < items.size(); i++) {
            Point2D p = items.get(Math.floorMod(swapIndex.getAndIncrement(), items.size()));
            if (frame == null || SlotProbe.redRatio(frame, p.x(), p.y(), cfg.probeSize()) < cfg.brokenThreshold()) {
                return p;
            }
        }
        return null;
    }

    /** Manual "item change": equips every listed item in order as one action. Returns false if nothing to do. */
    public boolean equipAll(ActionQueue queue) {
        RepairConfig cfg = config.get();
        if (cfg == null || cfg.swapItems().isEmpty()) return false;
        List<Point2D> items = cfg.swapItems();
        return queue.offer(new Action("repair-equip-all", PRIORITY, () -> {
            ActionSteps steps = new ActionSteps(pause, queue, PRIORITY);
            InventoryGate.Opened opened = openIfAllowed(cfg, steps);
            if (opened == InventoryGate.Opened.FAILED) return;
            try {
                for (Point2D p : items) {
                    input.rightClick(p.x(), p.y());
                    steps.pause(EQUIP_STEP_MS);
                }
                gate.parkCursor(input);
                swaps.addAndGet(items.size());
            } finally {
                if (opened == InventoryGate.Opened.BY_US) closeInventory(steps);
            }
        }));
    }

    private InventoryGate.Opened openIfAllowed(RepairConfig cfg, ActionSteps steps) {
        if (cfg.toggleInventory()) return gate.ensureOpen(input, steps);
        Boolean open = gate.openNow();
        return open == null || open ? InventoryGate.Opened.ALREADY : InventoryGate.Opened.FAILED;
    }

    private void closeInventory(ActionSteps steps) {
        input.tap(KeyCode.I);
        steps.pause(150);
    }

    public int repairCount() {
        return repairs.get();
    }

    public int swapCount() {
        return swaps.get();
    }

    /** Always selects the hammer's bar first: the active bar may have been changed by another module. */
    private void pressHammer(RepairConfig cfg) {
        KeyCode bar = key(cfg.hammerBarKey(), KeyCode.F1);
        KeyCode slot = key(cfg.hammerSlotKey(), KeyCode.DIGIT_7);
        KeyCode main = mainBar.get();
        input.tap(bar);
        input.tap(slot);
        if (main != null && !bar.equals(main) && cfg.returnToMainBar()) input.tap(main);
    }

    static KeyCode key(String name, KeyCode fallback) {
        try {
            return KeyCode.valueOf(name);
        } catch (RuntimeException e) {
            return fallback;
        }
    }

    static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
