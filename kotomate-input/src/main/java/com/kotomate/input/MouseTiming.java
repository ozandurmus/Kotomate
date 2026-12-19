package com.kotomate.input;

/**
 * Timing of one mouse click. Knight Online ignores a click whose button goes down the moment the cursor arrives or
 * is let go at once: the cursor has to rest on the target for a moment, and the button has to be held.
 *
 * @param settleMs wait between moving the cursor onto the target and pressing the button
 * @param holdMs   how long the button is held down
 */
public record MouseTiming(long settleMs, long holdMs) {
    public static final long MAX_SETTLE_MS = 2_000;
    public static final long MIN_HOLD_MS = 10;
    public static final long MAX_HOLD_MS = 1_000;
    /** What worked in the game (2026-12-18): rest 250 ms on the item, hold the button 120 ms. */
    public static final MouseTiming GAME_DEFAULT = new MouseTiming(250, 120);

    public MouseTiming {
        settleMs = Math.max(0, Math.min(MAX_SETTLE_MS, settleMs));
        holdMs = Math.max(MIN_HOLD_MS, Math.min(MAX_HOLD_MS, holdMs));
    }
}
