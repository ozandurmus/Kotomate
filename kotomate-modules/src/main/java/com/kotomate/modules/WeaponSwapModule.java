package com.kotomate.modules;

import com.kotomate.core.action.Action;
import com.kotomate.core.action.ActionQueue;
import com.kotomate.core.action.ActionSteps;
import com.kotomate.core.config.ProfileConfig.Point2D;
import com.kotomate.core.config.ProfileConfig.WeaponSwapConfig;
import com.kotomate.core.snapshot.Snapshot;
import com.kotomate.input.InputProvider;
import com.kotomate.vision.CapturedFrame;
import com.kotomate.vision.SlotProbe;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.LongConsumer;
import java.util.function.Supplier;

/**
 * Recovery-weapon swap with hysteresis (e.g. a mage's MP-recovery staff): below {@code low} the recovery weapon
 * should be worn, above {@code high} the main weapon; in between nothing changes. A swap is one queued action that
 * opens the inventory when needed (gate), checks what is worn against the learned samples, equips the other weapon
 * (right-click or drag) and confirms it. Without samples the module trusts its own record of the last swap.
 */
public final class WeaponSwapModule implements AutomationModule {
    static final int PRIORITY = 17;
    static final long RETRY_MS = 5_000;
    static final long EQUIP_WAIT_MS = 350;
    /** A worn-weapon sample at or above this similarity identifies the weapon. */
    public static final double SAMPLE_MATCH = 0.85;

    public enum Worn { MAIN, RECOVERY }

    private final InputProvider input;
    private final Supplier<WeaponSwapConfig> config;
    private final Supplier<CapturedFrame> mainSample;
    private final Supplier<CapturedFrame> recoverySample;
    private final LongConsumer pause;
    private final InventoryGate gate;
    private final AtomicInteger swaps = new AtomicInteger();
    private volatile Worn worn = Worn.MAIN;
    private volatile Long lastAttemptMs;

    public WeaponSwapModule(InputProvider input, Supplier<WeaponSwapConfig> config,
                            Supplier<CapturedFrame> mainSample, Supplier<CapturedFrame> recoverySample,
                            LongConsumer pause, InventoryGate gate) {
        if (input == null) throw new IllegalArgumentException("input must not be null");
        if (config == null) throw new IllegalArgumentException("config must not be null");
        this.input = input;
        this.config = config;
        this.mainSample = mainSample != null ? mainSample : () -> null;
        this.recoverySample = recoverySample != null ? recoverySample : () -> null;
        this.pause = pause != null ? pause : RepairSwapModule::sleep;
        this.gate = gate != null ? gate : InventoryGate.UNKNOWN;
    }

    @Override
    public String name() {
        return "WeaponSwapModule";
    }

    public Worn worn() {
        return worn;
    }

    public int swapCount() {
        return swaps.get();
    }

    /** What should be worn at {@code value}, given what is worn now (hysteresis). */
    static Worn wanted(WeaponSwapConfig cfg, double value, Worn now) {
        if (value < cfg.low()) return Worn.RECOVERY;
        if (value > cfg.high()) return Worn.MAIN;
        return now;
    }

    @Override
    public void evaluate(Snapshot snapshot, ActionQueue queue) {
        if (snapshot == null) throw new IllegalArgumentException("snapshot must not be null");
        if (queue == null) throw new IllegalArgumentException("queue must not be null");
        WeaponSwapConfig cfg = config.get();
        if (cfg == null || !cfg.enabled() || !cfg.ready()) return;
        var value = snapshot.bar(cfg.bar());
        if (value.isEmpty()) return;
        Worn target = wanted(cfg, value.getAsDouble(), worn);
        if (target == worn) return;
        long now = snapshot.timestampMs();
        if (lastAttemptMs != null && now - lastAttemptMs < RETRY_MS) return;
        if (queue.offer(new Action("weapon-swap", PRIORITY, () -> swapTo(cfg, target, queue)))) lastAttemptMs = now;
    }

    /** Which weapon the learned samples see at the worn slot; null when unknown (no samples / no frame). */
    Worn identify(WeaponSwapConfig cfg, CapturedFrame frame) {
        Point2D at = cfg.equippedSlot();
        CapturedFrame m = mainSample.get();
        CapturedFrame r = recoverySample.get();
        if (frame == null || at == null || m == null || r == null) return null;
        double sm = SlotProbe.similarity(frame, at.x(), at.y(), m);
        double sr = SlotProbe.similarity(frame, at.x(), at.y(), r);
        if (Math.max(sm, sr) < SAMPLE_MATCH) return null;
        return sm >= sr ? Worn.MAIN : Worn.RECOVERY;
    }

    private void swapTo(WeaponSwapConfig cfg, Worn target, ActionQueue queue) {
        ActionSteps steps = new ActionSteps(pause, queue, PRIORITY);
        InventoryGate.Opened opened = gate.ensureOpen(input, steps);
        if (opened == InventoryGate.Opened.FAILED) return;
        try {
            Worn seen = identify(cfg, gate.grab().get());
            if (seen == target) {
                worn = target; // already right (e.g. changed by hand)
                return;
            }
            Point2D from = cfg.swapSlot();
            if (cfg.drag() && cfg.equippedSlot() != null) {
                Point2D to = cfg.equippedSlot();
                // One uninterruptible drag: no safe point (and no queued action) between press and release, and
                // the button is always released, so the weapon can never stay on the cursor.
                input.moveMouse(from.x(), from.y());
                pause.accept(40);
                input.pressLeftMouse();
                try {
                    pause.accept(80);
                    input.moveMouse(to.x(), to.y());
                    pause.accept(80);
                } finally {
                    input.releaseLeftMouse();
                }
            } else {
                input.rightClick(from.x(), from.y());
            }
            gate.parkCursor(input); // the tooltip of the slot under the cursor would hide the worn weapon
            steps.pause(EQUIP_WAIT_MS);
            Worn after = identify(cfg, gate.grab().get());
            if (after == null || after == target) {
                worn = target;
                swaps.incrementAndGet();
            }
        } finally {
            if (opened == InventoryGate.Opened.BY_US && !Thread.currentThread().isInterrupted()) {
                input.tap(com.kotomate.input.KeyCode.I);
            }
        }
    }

    /** Forget the swap record (new run): assume the main weapon is worn. */
    public void reset() {
        worn = Worn.MAIN;
        lastAttemptMs = null;
    }
}
