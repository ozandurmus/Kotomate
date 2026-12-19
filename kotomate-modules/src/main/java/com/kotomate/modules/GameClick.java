package com.kotomate.modules;

import com.kotomate.input.InputProvider;

import java.util.function.LongConsumer;

/**
 * A click the game's UI reliably registers: the cursor is moved onto the target and rests there (the game must see
 * it hover), the button is held a moment, and the cursor stays on the target a little after the release, because
 * the game reads the cursor position on its own frame and may miss a click whose cursor has already left. The
 * button is always released, also when the thread is interrupted (F12) during the click.
 */
public final class GameClick {
    /** Rest on the target before pressing. */
    public static final long HOVER_MS = 120;
    /** Button held down. */
    public static final long HOLD_MS = 80;
    /** Rest on the target after the release, before anything moves the cursor away. */
    public static final long AFTER_MS = 150;

    /** In use: the defaults above until the app sets the user's "Tıklama" values. */
    private static volatile long hoverMs = HOVER_MS;
    private static volatile long holdMs = HOLD_MS;
    /** Steps of a drag's cursor path (the game must see the cursor travel, not jump). */
    static final int DRAG_STEPS = 6;
    static final long DRAG_STEP_MS = 25;

    private GameClick() {
    }

    /** Rest on the target before pressing and how long the button is held (Araçlar → Tıklama). */
    public static void setTiming(long hover, long hold) {
        hoverMs = Math.max(0, hover);
        holdMs = Math.max(10, hold);
    }

    public static long hoverMs() {
        return hoverMs;
    }

    public static long holdMs() {
        return holdMs;
    }

    /**
     * Drags the item at {@code (fromX, fromY)} onto {@code (toX, toY)} with the left button: rest on the item, press,
     * hold, move the cursor there in small steps, rest, release, rest. The button is always released, so an item can
     * never stay on the cursor.
     */
    public static void drag(InputProvider input, int fromX, int fromY, int toX, int toY, LongConsumer sleep) {
        LongConsumer rest = sleep != null ? sleep : GameClick::sleepThrough;
        input.moveMouse(fromX, fromY);
        rest.accept(hoverMs);
        input.pressLeftMouse();
        try {
            rest.accept(holdMs);
            for (int i = 1; i <= DRAG_STEPS; i++) {
                input.moveMouse(fromX + (toX - fromX) * i / DRAG_STEPS, fromY + (toY - fromY) * i / DRAG_STEPS);
                rest.accept(DRAG_STEP_MS);
            }
            rest.accept(hoverMs);
        } finally {
            input.releaseLeftMouse();
        }
        rest.accept(AFTER_MS);
    }

    public static void left(InputProvider input, int x, int y, LongConsumer sleep) {
        click(input, x, y, false, sleep);
    }

    public static void right(InputProvider input, int x, int y, LongConsumer sleep) {
        click(input, x, y, true, sleep);
    }

    private static void click(InputProvider input, int x, int y, boolean right, LongConsumer sleep) {
        LongConsumer rest = sleep != null ? sleep : GameClick::sleepThrough;
        input.moveMouse(x, y);
        rest.accept(hoverMs);
        if (right) input.pressRightMouse();
        else input.pressLeftMouse();
        try {
            rest.accept(holdMs);
        } finally {
            if (right) input.releaseRightMouse();
            else input.releaseLeftMouse();
        }
        rest.accept(AFTER_MS);
    }

    /** Sleeps the full time even if interrupted (a half click is worse than a late stop); keeps the interrupt. */
    static void sleepThrough(long ms) {
        boolean interrupted = Thread.interrupted();
        long end = System.nanoTime() + ms * 1_000_000L;
        long left;
        while ((left = end - System.nanoTime()) > 0) {
            try {
                Thread.sleep(Math.max(1, left / 1_000_000L));
            } catch (InterruptedException e) {
                interrupted = true;
            }
        }
        if (interrupted) Thread.currentThread().interrupt();
    }
}
