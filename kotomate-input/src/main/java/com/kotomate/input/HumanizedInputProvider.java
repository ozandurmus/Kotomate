package com.kotomate.input;

import java.util.concurrent.ThreadLocalRandom;
import java.util.random.RandomGenerator;

public final class HumanizedInputProvider implements InputProvider {
    private final InputProvider delegate;
    private final KeyTiming timing;
    private final RandomGenerator rng;
    private final Sleeper sleeper;

    public HumanizedInputProvider(InputProvider delegate) {
        this(delegate, KeyTiming.DEFAULT, ThreadLocalRandom.current(), Thread::sleep);
    }

    public HumanizedInputProvider(InputProvider delegate, KeyTiming timing, RandomGenerator rng, Sleeper sleeper) {
        if (delegate == null) throw new IllegalArgumentException("delegate must not be null");
        if (timing == null) throw new IllegalArgumentException("timing must not be null");
        if (rng == null) throw new IllegalArgumentException("rng must not be null");
        if (sleeper == null) throw new IllegalArgumentException("sleeper must not be null");
        this.delegate = delegate;
        this.timing = timing;
        this.rng = rng;
        this.sleeper = sleeper;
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
        delegate.pressKey(key);
        try {
            sleeper.sleep(timing.sampleHoldMs(rng));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            delegate.releaseKey(key);
        }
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
        delegate.moveMouse(x, y);
        delegate.pressLeftMouse();
        try {
            sleeper.sleep(timing.sampleHoldMs(rng));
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
        delegate.moveMouse(x, y);
        delegate.pressRightMouse();
        try {
            sleeper.sleep(timing.sampleHoldMs(rng));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            delegate.releaseRightMouse();
        }
    }
}
