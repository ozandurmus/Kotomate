package com.kotomate.modules;

import com.kotomate.core.action.ActionSteps;
import com.kotomate.core.config.ProfileConfig.Point2D;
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
 *
 * <p>{@code park} is a neutral screen point (away from the inventory and every read region) the cursor is moved to
 * after an item was clicked or dragged, so the game's item tooltip / hover highlight does not cover the slots and
 * bars read next. Null (or a supplier returning null) leaves the cursor where it is.
 */
public record InventoryGate(Supplier<CapturedFrame> grab, Predicate<CapturedFrame> isOpen, BooleanSupplier available,
                            Runnable onFailed, Supplier<Point2D> park) {
    /** Wait after pressing I before the window is checked again. */
    public static final long OPEN_WAIT_MS = 450;

    public static final InventoryGate UNKNOWN = new InventoryGate(() -> null, null, () -> false, null, null);

    public InventoryGate {
        if (grab == null) grab = () -> null;
        if (available == null) available = () -> true;
        if (onFailed == null) onFailed = () -> { };
        if (park == null) park = () -> null;
    }

    public InventoryGate(Supplier<CapturedFrame> grab, Predicate<CapturedFrame> isOpen, BooleanSupplier available,
                         Runnable onFailed) {
        this(grab, isOpen, available, onFailed, null);
    }

    public InventoryGate(Supplier<CapturedFrame> grab, Predicate<CapturedFrame> isOpen, BooleanSupplier available) {
        this(grab, isOpen, available, null, null);
    }

    /**
     * Moves the cursor off the item just clicked to the neutral {@link #park} point so its tooltip closes before the
     * next screen read. Does nothing without a park point or after F12 / stop (no input is sent then).
     */
    public void parkCursor(InputProvider input) {
        if (input == null || Thread.currentThread().isInterrupted()) return;
        Point2D p = park.get();
        if (p != null) input.moveMouse(p.x(), p.y());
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
