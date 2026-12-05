package com.kotomate.modules;

import com.kotomate.core.action.Action;
import com.kotomate.core.action.ActionQueue;
import com.kotomate.core.config.ProfileConfig.Point2D;
import com.kotomate.core.config.ProfileConfig.RepairConfig;
import com.kotomate.core.snapshot.Snapshot;
import com.kotomate.input.InputProvider;
import com.kotomate.input.KeyCode;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.LongConsumer;
import java.util.function.Supplier;

/**
 * Watches the red-tint ratio around the equipped weapon (snapshot value {@link #PROBE}). When it reaches the
 * broken threshold it first presses the repair hammer once; if the weapon is still broken after the cooldown it
 * equips the next backup item (right-click in the inventory). Each step runs as one queued action, so no other
 * module's key press can land in the middle of it.
 */
public final class RepairSwapModule implements AutomationModule {
    /** Snapshot value name carrying the red ratio (0..1) measured around the weapon slot. */
    public static final String PROBE = "repair.red";
    static final int PRIORITY = 18;

    private final InputProvider input;
    private final Supplier<RepairConfig> config;
    private final Supplier<KeyCode> mainBar;
    private final LongConsumer pause;
    private final AtomicInteger swapIndex = new AtomicInteger();
    private final AtomicInteger repairs = new AtomicInteger();
    private final AtomicInteger swaps = new AtomicInteger();
    private Long lastActionMs;
    private boolean hammerTried;

    public RepairSwapModule(InputProvider input, Supplier<RepairConfig> config, Supplier<KeyCode> mainBar,
                            LongConsumer pause) {
        if (input == null) throw new IllegalArgumentException("input must not be null");
        if (config == null) throw new IllegalArgumentException("config must not be null");
        this.input = input;
        this.config = config;
        this.mainBar = mainBar != null ? mainBar : () -> null;
        this.pause = pause != null ? pause : RepairSwapModule::sleep;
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
        var red = snapshot.bar(PROBE);
        if (red.isEmpty()) return;
        if (red.getAsDouble() < cfg.brokenThreshold()) {
            hammerTried = false;
            return;
        }
        long now = snapshot.timestampMs();
        if (lastActionMs != null && now - lastActionMs < cfg.cooldownMs()) return;

        boolean canSwap = cfg.swapEnabled() && !cfg.swapItems().isEmpty();
        Action action;
        boolean hammer = cfg.useHammer() && (!hammerTried || !canSwap);
        if (hammer) {
            action = new Action("repair-hammer", PRIORITY, () -> {
                pressHammer(cfg);
                repairs.incrementAndGet();
            });
        } else if (canSwap) {
            List<Point2D> items = cfg.swapItems();
            Point2D item = items.get(Math.floorMod(swapIndex.get(), items.size()));
            action = new Action("repair-swap", PRIORITY, () -> {
                equip(cfg, List.of(item));
                swaps.incrementAndGet();
            });
        } else {
            return;
        }
        if (queue.offer(action)) {
            lastActionMs = now;
            if (hammer) hammerTried = true;
            else swapIndex.incrementAndGet();
        }
    }

    /** Manual "item change": equips every listed item in order as one action. Returns false if nothing to do. */
    public boolean equipAll(ActionQueue queue) {
        RepairConfig cfg = config.get();
        if (cfg == null || cfg.swapItems().isEmpty()) return false;
        List<Point2D> items = cfg.swapItems();
        return queue.offer(new Action("repair-equip-all", PRIORITY, () -> equip(cfg, items)));
    }

    public int repairCount() {
        return repairs.get();
    }

    public int swapCount() {
        return swaps.get();
    }

    private void pressHammer(RepairConfig cfg) {
        KeyCode bar = key(cfg.hammerBarKey(), KeyCode.F1);
        KeyCode slot = key(cfg.hammerSlotKey(), KeyCode.DIGIT_7);
        KeyCode main = mainBar.get();
        boolean switchBar = main != null && !bar.equals(main);
        if (switchBar) input.tap(bar);
        input.tap(slot);
        if (switchBar && cfg.returnToMainBar()) input.tap(main);
    }

    private void equip(RepairConfig cfg, List<Point2D> items) {
        long step = 350;
        if (cfg.toggleInventory()) {
            input.tap(KeyCode.I);
            pause.accept(step);
        }
        for (Point2D p : items) {
            input.rightClick(p.x(), p.y());
            pause.accept(step);
        }
        if (cfg.toggleInventory()) input.tap(KeyCode.I);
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
