package com.kotomate.modules;

import com.kotomate.core.action.Action;
import com.kotomate.core.action.ActionQueue;
import com.kotomate.core.action.ActionSteps;
import com.kotomate.core.config.ProfileConfig.Point2D;
import com.kotomate.core.config.ProfileConfig.RepairConfig;
import com.kotomate.core.logging.Log;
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
 * inventory). With an inventory anchor and "open inventory if needed" on (the default), the inventory is kept
 * open while the module is on: when it is found closed (two readings in a row) it is opened again, retried every
 * {@link #OPEN_RETRY_MS} ({@link #OPEN_SLOW_RETRY_MS} after {@link #SLOW_AFTER_FAILS} failed tries), the weapon slot
 * is checked and the inventory is left open. It never toggles while the last reading shows the inventory open.
 * One backup per attempt: a slow right-click ({@link GameClick}), the mouse leaves the slots, then the weapon slot
 * is read again after {@link #VERIFY_WAIT_MS}; a still broken weapon tries the next backup on the next cycle.
 * Swaps and repairs are at least {@link #MIN_ACTION_GAP_MS} apart.
 * After a right-click on an item the mouse leaves the inventory slots, so the cursor does not cover the icons the
 * probes read. Each cycle is one queued action with abortable, potion-yielding steps.
 */
public final class RepairSwapModule implements AutomationModule {
    /** Snapshot value name carrying the red ratio (0..1) measured around the weapon slot. */
    public static final String PROBE = "repair.red";
    /** Snapshot value name: 1 when the inventory anchor matches, 0 when not (absent without an anchor). */
    public static final String INVENTORY_PROBE = "inv.open";
    static final int PRIORITY = 18;
    /** How often a closed inventory is opened again while the module is on. */
    static final long OPEN_RETRY_MS = 2_000;
    /** Retry gap after {@link #SLOW_AFTER_FAILS} failed opens in a row. */
    static final long OPEN_SLOW_RETRY_MS = 5_000;
    static final int SLOW_AFTER_FAILS = 5;
    /**
     * The inventory must read closed this long without a break before it is opened: a tooltip over the anchor (the
     * mouse resting on an item) must not make the bot toggle an inventory that is in fact open.
     */
    static final long CLOSED_CONFIRM_MS = 3_000;
    /** Margin (px) around the inventory points (anchor, weapon, backups) where the mouse counts as "on the inventory". */
    static final int INVENTORY_AREA_MARGIN_PX = 120;
    /** Wait after equipping a backup before the weapon slot is read again. */
    static final long VERIFY_WAIT_MS = 900;
    /** Shortest gap between two repairs / swaps, whatever the configured cooldown. */
    static final long MIN_ACTION_GAP_MS = 1_500;
    /** Distance (px) from a probed slot within which the mouse is considered to cover it. */
    static final int COVER_PX = 24;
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
    /** Since when the inventory has read closed without a break (null: it read open, or the mouse is over it). */
    private volatile Long closedSinceMs;
    private volatile boolean hammerTried;
    /** Failed opens in a row; reset once the inventory is seen open. */
    private final AtomicInteger failedOpens = new AtomicInteger();
    private volatile Supplier<Point2D> pointer = () -> null;
    private volatile Supplier<Point2D> park = () -> null;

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

    /**
     * Where the mouse goes after the module right-clicks an item: back to {@code pointer} (the position before the
     * click) unless that covers the weapon slot or a backup item, else to {@code park} (a neutral spot). Either may
     * return null; with neither the mouse is moved just off the clicked item.
     */
    public void setMouseReturn(Supplier<Point2D> pointer, Supplier<Point2D> park) {
        this.pointer = pointer != null ? pointer : () -> null;
        this.park = park != null ? park : () -> null;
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
        if (cfg == null || !cfg.enabled() || cfg.weaponSlot() == null) {
            failedOpens.set(0);
            return;
        }
        long now = snapshot.timestampMs();
        var red = snapshot.bar(PROBE);
        if (red.isPresent() || snapshot.bar(INVENTORY_PROBE).orElse(0) >= 1.0) {
            failedOpens.set(0);
            closedSinceMs = null;
        }
        if (red.isPresent()) {
            if (red.getAsDouble() < cfg.brokenThreshold()) {
                hammerTried = false;
                return;
            }
            if (lastActionMs != null && now - lastActionMs < gap(cfg)) return;
            if (queue.offer(cycle(cfg, queue, red.getAsDouble(), now))) lastActionMs = now;
            return;
        }
        // No reading: the inventory is closed. Keep it open while the module is on: open it, check, leave it open.
        if (!gate.known() || !cfg.toggleInventory()) return;
        // A tooltip under the mouse can hide the anchor: while the mouse is on the inventory, "closed" means nothing.
        Point2D mouse = pointer.get();
        if (mouse != null && onInventory(cfg, mouse)) {
            closedSinceMs = null;
            return;
        }
        Long since = closedSinceMs;
        if (since == null) {
            closedSinceMs = now;
            return;
        }
        if (now - since < CLOSED_CONFIRM_MS) return;
        long retry = failedOpens.get() >= SLOW_AFTER_FAILS ? OPEN_SLOW_RETRY_MS : OPEN_RETRY_MS;
        if (lastClosedCheckMs != null && now - lastClosedCheckMs < retry) return;
        if (queue.offer(cycle(cfg, queue, null, now))) lastClosedCheckMs = now;
    }

    /**
     * One check: opens the inventory if needed (and leaves it open), measures the weapon slot and, if it is broken,
     * presses the hammer or equips a backup. A check started from a closed inventory ({@code observed} null) only
     * acts when the cooldown since the last repair / swap has passed.
     */
    private Action cycle(RepairConfig cfg, ActionQueue queue, Double observed, long now) {
        return new Action("repair-cycle", PRIORITY, () -> {
            ActionSteps steps = new ActionSteps(pause, queue, PRIORITY);
            // The frame that queued this cycle already showed the inventory open: never toggle on top of it.
            InventoryGate.Opened opened = observed != null ? InventoryGate.Opened.ALREADY : openIfAllowed(cfg, steps);
            if (opened == InventoryGate.Opened.FAILED) {
                int n = failedOpens.incrementAndGet();
                Log.warn("RepairSwapModule", "Envanter açılamadı (" + n + ". deneme), "
                        + (n >= SLOW_AFTER_FAILS ? OPEN_SLOW_RETRY_MS : OPEN_RETRY_MS) / 1000 + " sn sonra tekrar");
                return;
            }
            if (opened == InventoryGate.Opened.BY_US) {
                failedOpens.set(0);
                Log.info("RepairSwapModule", "Envanter açıldı");
            }
            CapturedFrame frame = gate.grab().get();
            Double measured = frame != null
                    ? SlotProbe.redRatio(frame, cfg.weaponSlot().x(), cfg.weaponSlot().y(), cfg.probeSize())
                    : observed;
            if (measured == null || measured < cfg.brokenThreshold()) {
                hammerTried = false;
                return;
            }
            if (observed == null) {
                Long last = lastActionMs;
                if (last != null && now - last < gap(cfg)) return;
                lastActionMs = now;
            }
            boolean canSwap = cfg.swapEnabled() && !cfg.swapItems().isEmpty();
            Point2D backup = canSwap && (hammerTried || !cfg.useHammer()) ? healthyBackup(cfg, frame) : null;
            if (backup != null && Boolean.FALSE.equals(gate.openNow())) {
                // Never click into the game world: the inventory must still be open right before the click.
                Log.info("RepairSwapModule", "Envanter tıklamadan hemen önce kapalı göründü; tıklama atlandı");
                return;
            }
            if (backup != null) {
                Point2D before = pointer.get();
                Log.info("RepairSwapModule", String.format(java.util.Locale.ROOT,
                        "Silah kırık (kırmızı %%%d), yedek item (%d, %d) sağ tık", Math.round(measured * 100),
                        backup.x(), backup.y()));
                GameClick.right(input, backup.x(), backup.y(), pause);
                moveOffSlots(cfg, before, backup);
                swaps.incrementAndGet();
                steps.pause(VERIFY_WAIT_MS);
                CapturedFrame after = gate.grab().get();
                if (after != null) {
                    double red2 = SlotProbe.redRatio(after, cfg.weaponSlot().x(), cfg.weaponSlot().y(),
                            cfg.probeSize());
                    Log.info("RepairSwapModule", String.format(java.util.Locale.ROOT,
                            "Değişim sonrası kırmızı %%%d: %s", Math.round(red2 * 100),
                            red2 < cfg.brokenThreshold() ? "silah sağlam" : "hâlâ kırık, sonraki döngüde diğer yedek"));
                }
            } else if (cfg.useHammer()) {
                pressHammer(cfg);
                repairs.incrementAndGet();
                hammerTried = true;
            }
        });
    }

    /** True when {@code p} lies in the box around the anchor, weapon slot and backups (plus a margin). */
    boolean onInventory(RepairConfig cfg, Point2D p) {
        Point2D anchor = inventoryAnchor.get();
        int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, maxY = Integer.MIN_VALUE;
        List<Point2D> pts = new java.util.ArrayList<>(cfg.swapItems());
        pts.add(cfg.weaponSlot());
        if (anchor != null) pts.add(anchor);
        for (Point2D q : pts) {
            if (q == null) continue;
            minX = Math.min(minX, q.x());
            minY = Math.min(minY, q.y());
            maxX = Math.max(maxX, q.x());
            maxY = Math.max(maxY, q.y());
        }
        if (minX == Integer.MAX_VALUE) return false;
        int m = INVENTORY_AREA_MARGIN_PX;
        return p.x() >= minX - m && p.x() <= maxX + m && p.y() >= minY - m && p.y() <= maxY + m;
    }

    private volatile Supplier<Point2D> inventoryAnchor = () -> null;

    /** The inventory anchor point (screen), used to tell when the mouse is on the inventory window. */
    public void setInventoryAnchor(Supplier<Point2D> anchor) {
        this.inventoryAnchor = anchor != null ? anchor : () -> null;
    }

    static long gap(RepairConfig cfg) {
        return Math.max(cfg.cooldownMs(), MIN_ACTION_GAP_MS);
    }

    /** Failed opens in a row (0 once the inventory is seen open). */
    public int failedOpens() {
        return failedOpens.get();
    }

    /**
     * Moves the mouse off the inventory slots after a right-click on {@code clicked}: back to {@code before} if that
     * does not cover a probed slot, else to the park point, else just below-right of the clicked slot.
     */
    void moveOffSlots(RepairConfig cfg, Point2D before, Point2D clicked) {
        Point2D target = before != null && !coversSlot(cfg, before) ? before : park.get();
        if (target == null || coversSlot(cfg, target)) {
            target = new Point2D(clicked.x() + 4 * COVER_PX, clicked.y() + 4 * COVER_PX);
        }
        input.moveMouse(target.x(), target.y());
    }

    static boolean coversSlot(RepairConfig cfg, Point2D p) {
        if (near(p, cfg.weaponSlot())) return true;
        for (Point2D s : cfg.swapItems()) if (near(p, s)) return true;
        return false;
    }

    private static boolean near(Point2D p, Point2D slot) {
        return slot != null && Math.abs(p.x() - slot.x()) <= COVER_PX && Math.abs(p.y() - slot.y()) <= COVER_PX;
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
                Point2D before = pointer.get();
                if (Boolean.FALSE.equals(gate.openNow())) {
                    Log.info("RepairSwapModule", "Envanter kapalı göründü; item değiştirme atlandı");
                    return;
                }
                for (Point2D p : items) {
                    GameClick.right(input, p.x(), p.y(), pause);
                    steps.pause(EQUIP_STEP_MS);
                }
                moveOffSlots(cfg, before, items.get(items.size() - 1));
                swaps.addAndGet(items.size());
            } finally {
                // While Rpr is on the inventory stays open; a manual change with Rpr off restores it.
                if (opened == InventoryGate.Opened.BY_US && !cfg.enabled()) closeInventory(steps);
            }
        }));
    }

    private InventoryGate.Opened openIfAllowed(RepairConfig cfg, ActionSteps steps) {
        if (cfg.toggleInventory()) return gate.ensureOpen(input, steps, pause, pointer.get());
        Boolean open = gate.openNow();
        return open == null || open ? InventoryGate.Opened.ALREADY : InventoryGate.Opened.FAILED;
    }

    private void closeInventory(ActionSteps steps) {
        gate.toggle(input, pause);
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
