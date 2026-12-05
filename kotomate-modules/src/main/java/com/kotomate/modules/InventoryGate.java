package com.kotomate.modules;

import com.kotomate.core.action.ActionSteps;
import com.kotomate.input.InputProvider;
import com.kotomate.input.KeyCode;
import com.kotomate.vision.CapturedFrame;

import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Knows whether the inventory window is open (by comparing a learned anchor sample against a fresh capture) and
 * can open it with {@code I} when it is closed. While no anchor is calibrated ({@code available} false) the state
 * is unknown and the gate trusts the caller (legacy behaviour: assume open).
 */
public record InventoryGate(Supplier<CapturedFrame> grab, Predicate<CapturedFrame> isOpen, BooleanSupplier available,
                            Runnable onFailed) {
    /** Wait after pressing I before the window is checked again. */
    public static final long OPEN_WAIT_MS = 450;

    public static final InventoryGate UNKNOWN = new InventoryGate(() -> null, null, () -> false);

    public InventoryGate {
        if (grab == null) grab = () -> null;
        if (available == null) available = () -> true;
        if (onFailed == null) onFailed = () -> { };
    }

    public InventoryGate(Supplier<CapturedFrame> grab, Predicate<CapturedFrame> isOpen, BooleanSupplier available) {
        this(grab, isOpen, available, null);
    }

    public boolean known() {
        return isOpen != null && available.getAsBoolean();
    }

    /** True / false from a fresh capture; null when unknown (no anchor or no frame). */
    public Boolean openNow() {
        if (!known()) return null;
        CapturedFrame f = grab.get();
        return f == null ? null : isOpen.test(f);
    }

    /**
     * Makes sure the inventory is open. Returns {@code Opened.ALREADY} when it was open (or the state is unknown),
     * {@code Opened.BY_US} when this call opened it, and {@code Opened.FAILED} (after calling {@code onFailed}) when it
     * is still closed after I.
     */
    public Opened ensureOpen(InputProvider input, ActionSteps steps) {
        Boolean open = openNow();
        if (open == null || open) return Opened.ALREADY;
        input.tap(KeyCode.I);
        steps.pause(OPEN_WAIT_MS);
        Boolean now = openNow();
        if (now == null || now) return Opened.BY_US;
        onFailed.run();
        return Opened.FAILED;
    }

    public enum Opened { ALREADY, BY_US, FAILED }
}
