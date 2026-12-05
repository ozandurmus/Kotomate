package com.kotomate.input;

import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

/**
 * Switchable front for the real provider. With dry run off every call goes straight through; with it on nothing
 * reaches the game: each key tap and mouse click is described to the sink instead ("tuş F1", "sağ tık
 * (812, 440)"), so a live session can be checked without touching the character. {@link #releaseAll()} always
 * goes to the real provider.
 */
public final class DryRunInputProvider implements InputProvider {
    private final InputProvider real;
    private final Consumer<String> sink;
    private final AtomicLong suppressed = new AtomicLong();
    private volatile boolean dryRun;

    public DryRunInputProvider(InputProvider real, Consumer<String> sink) {
        if (real == null) throw new IllegalArgumentException("real must not be null");
        this.real = real;
        this.sink = sink != null ? sink : s -> { };
    }

    public void setDryRun(boolean on) {
        dryRun = on;
    }

    public boolean dryRun() {
        return dryRun;
    }

    /** Inputs swallowed by dry run since start-up. */
    public long suppressedCount() {
        return suppressed.get();
    }

    /** "DIGIT_3" -> "3", other names unchanged. */
    static String name(KeyCode key) {
        String n = String.valueOf(key);
        return n.startsWith("DIGIT_") ? n.substring(6) : n;
    }

    private void record(String text) {
        suppressed.incrementAndGet();
        sink.accept(text);
    }

    @Override
    public void pressKey(KeyCode key) {
        if (dryRun) record("tuş bas " + name(key));
        else real.pressKey(key);
    }

    @Override
    public void releaseKey(KeyCode key) {
        if (dryRun) record("tuş bırak " + name(key));
        else real.releaseKey(key);
    }

    @Override
    public void releaseAll() {
        real.releaseAll();
    }

    @Override
    public void tap(KeyCode key) {
        if (dryRun) record("tuş " + name(key));
        else real.tap(key);
    }

    @Override
    public void moveMouse(int x, int y) {
        if (dryRun) record("fare (" + x + ", " + y + ")");
        else real.moveMouse(x, y);
    }

    @Override
    public void pressLeftMouse() {
        if (dryRun) record("sol tuş bas");
        else real.pressLeftMouse();
    }

    @Override
    public void releaseLeftMouse() {
        if (dryRun) record("sol tuş bırak");
        else real.releaseLeftMouse();
    }

    @Override
    public void leftClick(int x, int y) {
        if (dryRun) record("sol tık (" + x + ", " + y + ")");
        else real.leftClick(x, y);
    }

    @Override
    public void pressRightMouse() {
        if (dryRun) record("sağ tuş bas");
        else real.pressRightMouse();
    }

    @Override
    public void releaseRightMouse() {
        if (dryRun) record("sağ tuş bırak");
        else real.releaseRightMouse();
    }

    @Override
    public void rightClick(int x, int y) {
        if (dryRun) record("sağ tık (" + x + ", " + y + ")");
        else real.rightClick(x, y);
    }
}
