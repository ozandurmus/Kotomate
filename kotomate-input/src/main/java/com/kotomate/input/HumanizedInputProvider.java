package com.kotomate.input;

import java.util.concurrent.ThreadLocalRandom;
import java.util.random.RandomGenerator;

/**
 * Adds human-like timing to a raw provider: a random hold on every key and mouse button and, with gaps on (the
 * default for the app), a short pause after each key tap and between moving the mouse and clicking, so a bar
 * switch and the slot key that follows are not sent within the same millisecond.
 */
public final class HumanizedInputProvider implements InputProvider {
    /** Random pause after a tap before the next input (ms). */
    static final long GAP_MIN_MS = 20;
    static final long GAP_MAX_MS = 60;
    /** Random pause between moving the cursor and pressing a mouse button (ms). */
    static final long SETTLE_MIN_MS = 30;
    static final long SETTLE_MAX_MS = 50;

    private final InputProvider delegate;
    private final boolean gaps;
    private final KeyTiming timing;
    private final RandomGenerator rng;
    private final Sleeper sleeper;
    /** Set by the app: fixed settle / hold for mouse clicks instead of the short random ones. */
    private volatile MouseTiming mouseTiming;

    public HumanizedInputProvider(InputProvider delegate) {
        this(delegate, KeyTiming.DEFAULT, ThreadLocalRandom.current(), Thread::sleep, true);
    }

    /** Hold-time humanization only (no gaps). */
    public HumanizedInputProvider(InputProvider delegate, KeyTiming timing, RandomGenerator rng, Sleeper sleeper) {
        this(delegate, timing, rng, sleeper, false);
    }

    public HumanizedInputProvider(InputProvider delegate, KeyTiming timing, RandomGenerator rng, Sleeper sleeper,
                                  boolean gaps) {
        if (delegate == null) throw new IllegalArgumentException("delegate must not be null");
        if (timing == null) throw new IllegalArgumentException("timing must not be null");
        if (rng == null) throw new IllegalArgumentException("rng must not be null");
        if (sleeper == null) throw new IllegalArgumentException("sleeper must not be null");
        this.delegate = delegate;
        this.timing = timing;
        this.rng = rng;
        this.sleeper = sleeper;
        this.gaps = gaps;
    }

    /**
     * Runs one complete input (press, hold, release, gap) with real timing even if the thread was interrupted
     * (F12 / crit abort): a key sent with a 0 ms hold may be dropped by the game. The interrupt is restored
     * afterwards so the caller still stops at its next safe point.
     */
    private void whole(Runnable input) {
        boolean interrupted = Thread.interrupted();
        try {
            input.run();
        } finally {
            if (interrupted) Thread.currentThread().interrupt();
        }
    }

    private void pause(long ms) {
        try {
            sleeper.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private void gapAfterTap() {
        if (gaps) pause(rng.nextLong(GAP_MIN_MS, GAP_MAX_MS + 1));
    }

    /**
     * Mouse clicks rest {@code settleMs} on the target and hold the button {@code holdMs} (the game ignores quick
     * clicks); null goes back to the short random settle and hold. Keys are not affected.
     */
    public void setMouseTiming(MouseTiming timing) {
        this.mouseTiming = timing;
    }

    public MouseTiming mouseTiming() {
        return mouseTiming;
    }

    private void settleAfterMove() {
        MouseTiming m = mouseTiming;
        if (m != null) {
            if (m.settleMs() > 0) pause(m.settleMs());
        } else if (gaps) {
            pause(rng.nextLong(SETTLE_MIN_MS, SETTLE_MAX_MS + 1));
        }
    }

    private long clickHoldMs() {
        MouseTiming m = mouseTiming;
        return m != null ? m.holdMs() : timing.sampleHoldMs(rng);
    }

    @Override
    public void pressKey(KeyCode key) {
        delegate.pressKey(key);
    }

    @Override
    public void releaseKey(KeyCode key) {
        delegate.releaseKey(key);
    }

    @Override
    public void releaseAll() {
        delegate.releaseAll();
    }

    @Override
    public void tap(KeyCode key) {
        whole(() -> tapNow(key));
    }

    private void tapNow(KeyCode key) {
        delegate.pressKey(key);
        try {
            sleeper.sleep(timing.sampleHoldMs(rng));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            delegate.releaseKey(key);
        }
        gapAfterTap();
    }

    @Override
    public void moveMouse(int x, int y) {
        delegate.moveMouse(x, y);
    }

    @Override
    public void pressLeftMouse() {
        delegate.pressLeftMouse();
    }

    @Override
    public void releaseLeftMouse() {
        delegate.releaseLeftMouse();
    }

    @Override
    public void leftClick(int x, int y) {
        whole(() -> leftClickNow(x, y));
    }

    private void leftClickNow(int x, int y) {
        delegate.moveMouse(x, y);
        settleAfterMove();
        delegate.pressLeftMouse();
        try {
            sleeper.sleep(clickHoldMs());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            delegate.releaseLeftMouse();
        }
    }

    @Override
    public void pressRightMouse() {
        delegate.pressRightMouse();
    }

    @Override
    public void releaseRightMouse() {
        delegate.releaseRightMouse();
    }

    @Override
    public void rightClick(int x, int y) {
        whole(() -> rightClickNow(x, y));
    }

    private void rightClickNow(int x, int y) {
        delegate.moveMouse(x, y);
        settleAfterMove();
        delegate.pressRightMouse();
        try {
            sleeper.sleep(clickHoldMs());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            delegate.releaseRightMouse();
        }
    }
}
