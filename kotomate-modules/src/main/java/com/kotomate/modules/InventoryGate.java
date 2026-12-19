package com.kotomate.modules;

import com.kotomate.core.action.ActionSteps;
import com.kotomate.core.config.ProfileConfig.Point2D;
import com.kotomate.core.logging.Log;
import com.kotomate.input.InputProvider;
import com.kotomate.input.KeyCode;
import com.kotomate.vision.CapturedFrame;

import java.util.function.BooleanSupplier;
import java.util.function.LongConsumer;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Knows whether the inventory window is open (by comparing a learned anchor sample against a fresh capture) and
 * can open it when it is closed: with a left-click on the calibrated inventory button ({@code button}), or with
 * {@code I} while no button is set. Both toggle the window, so the gate only toggles after the inventory was seen
 * closed twice in a row, and waits up to {@link #OPEN_TIMEOUT_MS} for it to appear. While no anchor is calibrated
 * ({@code available} false) the state is unknown and the gate trusts the caller (legacy behaviour: assume open).
 */
public record InventoryGate(Supplier<CapturedFrame> grab, Predicate<CapturedFrame> isOpen, BooleanSupplier available,
                            Runnable onFailed, Supplier<Point2D> button) {
    /** Wait after a toggle (I or button) before the window is expected, e.g. around a TP. */
    public static final long OPEN_WAIT_MS = 450;
    /** Longest wait for the window to appear after a toggle. */
    public static final long OPEN_TIMEOUT_MS = 3000;
    /** Poll step while waiting, and the gap between the two "closed" readings before a toggle. */
    public static final long POLL_MS = 150;
    /** After a button click the mouse moves this far up, off the button and its tooltip. */
    static final int BUTTON_PARK_UP_PX = 150;
    /**
     * Before the button is clicked the mouse first lands this far off its centre and rests a moment, then moves onto
     * it: the game misses some clicks after a single jump onto the button, a move inside it makes it notice the
     * hover.
     */
    static final int NUDGE_PX = 2;
    static final long NUDGE_MS = 80;

    public static final InventoryGate UNKNOWN = new InventoryGate(() -> null, null, () -> false);

    public InventoryGate {
        if (grab == null) grab = () -> null;
        if (available == null) available = () -> true;
        if (onFailed == null) onFailed = () -> { };
        if (button == null) button = () -> null;
    }

    public InventoryGate(Supplier<CapturedFrame> grab, Predicate<CapturedFrame> isOpen, BooleanSupplier available,
                         Runnable onFailed) {
        this(grab, isOpen, available, onFailed, null);
    }

    public InventoryGate(Supplier<CapturedFrame> grab, Predicate<CapturedFrame> isOpen, BooleanSupplier available) {
        this(grab, isOpen, available, null, null);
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

    /** Opens or closes the inventory: a click on the inventory button when one is set, else {@code I}. */
    public void toggle(InputProvider input) {
        toggle(input, null);
    }

    /**
     * Like {@link #toggle(InputProvider)}; {@code clickSleep} times the slow click on the button (null: real time).
     * The button is clicked the way the game registers it (hover, hold, rest: {@link GameClick}), then the mouse
     * moves off it.
     */
    public void toggle(InputProvider input, LongConsumer clickSleep) {
        toggle(input, clickSleep, null);
    }

    /**
     * Toggles; after a button click the mouse jumps straight back to {@code returnTo} (where it was before), or just
     * above the button when that is unknown. Every move is one direct jump, never a glide.
     */
    public void toggle(InputProvider input, LongConsumer clickSleep, Point2D returnTo) {
        Point2D b = button.get();
        if (b == null) {
            input.tap(KeyCode.I);
            return;
        }
        LongConsumer rest = clickSleep != null ? clickSleep : GameClick::sleepThrough;
        input.moveMouse(b.x() + NUDGE_PX, b.y() + NUDGE_PX);
        rest.accept(NUDGE_MS);
        GameClick.left(input, b.x(), b.y(), clickSleep);
        if (returnTo != null) input.moveMouse(returnTo.x(), returnTo.y());
        else input.moveMouse(b.x(), Math.max(0, b.y() - BUTTON_PARK_UP_PX));
    }

    /**
     * Makes sure the inventory is open. Returns {@code Opened.ALREADY} when it was open (or the state is unknown),
     * {@code Opened.BY_US} when this call opened it, and {@code Opened.FAILED} (after calling {@code onFailed}) when it
     * is still closed {@link #OPEN_TIMEOUT_MS} after the toggle. A single "closed" reading (a tooltip over the anchor,
     * a fading window) is not enough: the inventory must look closed twice before it is toggled.
     */
    public Opened ensureOpen(InputProvider input, ActionSteps steps) {
        return ensureOpen(input, steps, null);
    }

    /** {@link #ensureOpen(InputProvider, ActionSteps)} with {@code clickSleep} timing the button click. */
    public Opened ensureOpen(InputProvider input, ActionSteps steps, LongConsumer clickSleep) {
        return ensureOpen(input, steps, clickSleep, null);
    }

    /** As above; {@code returnTo} is where the mouse goes after a button click (see {@link #toggle}). */
    public Opened ensureOpen(InputProvider input, ActionSteps steps, LongConsumer clickSleep, Point2D returnTo) {
        Boolean open = openNow();
        if (open == null || open) return Opened.ALREADY;
        steps.pause(POLL_MS);
        open = openNow();
        if (open == null || open) return Opened.ALREADY;
        toggle(input, clickSleep, returnTo);
        if (waitOpen(steps)) return Opened.BY_US;
        if (button.get() != null) {
            // The game missed the button click (the window stayed closed the whole wait): I opens it as well.
            Log.info("InventoryGate", "Envanter butonu tıklaması tutmadı; I tuşuyla açılıyor");
            input.tap(KeyCode.I);
            if (waitOpen(steps)) return Opened.BY_US;
        }
        onFailed.run();
        return Opened.FAILED;
    }

    /** Polls up to {@link #OPEN_TIMEOUT_MS}; true as soon as the window is seen (or the state is unknown). */
    private boolean waitOpen(ActionSteps steps) {
        for (long waited = 0; waited < OPEN_TIMEOUT_MS; waited += POLL_MS) {
            steps.pause(POLL_MS);
            Boolean now = openNow();
            if (now == null || now) return true;
        }
        return false;
    }

    public enum Opened { ALREADY, BY_US, FAILED }
}
