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
    private volatile Consumer<String> trace = s -> { };
    private volatile String lastBarKey;

    public DryRunInputProvider(InputProvider real, Consumer<String> sink) {
        if (real == null) throw new IllegalArgumentException("real must not be null");
        this.real = real;
        this.sink = sink != null ? sink : s -> { };
    }

    public void setDryRun(boolean on) {
        dryRun = on;
    }

    /** Told about every input that really goes to the game (session log); dry-run inputs go to the sink. */
    public void setTrace(Consumer<String> trace) {
        this.trace = trace != null ? trace : s -> { };
    }

    private void sent(String text) {
        try {
            trace.accept(text);
        } catch (RuntimeException e) {
            // logging must never stop an input
        }
    }

    public boolean dryRun() {
        return dryRun;
    }

    /** Inputs swallowed by dry run since start-up. */
    public long suppressedCount() {
        return suppressed.get();
    }

    /** The skill bar key (F1..F10) pressed last by anything, or null before the first one. */
    public String lastBarKey() {
        return lastBarKey;
    }

    private void noteBar(KeyCode key) {
        String n = String.valueOf(key);
        if (n.matches("F([1-9]|10)")) lastBarKey = n;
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
        noteBar(key);
        if (dryRun) record("tuş bas " + name(key));
        else {
            sent("tuş bas " + name(key));
            real.pressKey(key);
        }
    }

    @Override
    public void releaseKey(KeyCode key) {
        if (dryRun) record("tuş bırak " + name(key));
        else {
            sent("tuş bırak " + name(key));
            real.releaseKey(key);
        }
    }

    @Override
    public void releaseAll() {
        if (!dryRun) sent("tüm tuşlar bırak");
        real.releaseAll();
    }

    @Override
    public void tap(KeyCode key) {
        noteBar(key);
        if (dryRun) record("tuş " + name(key));
        else {
            sent("tuş " + name(key));
            real.tap(key);
        }
    }

    @Override
    public void moveMouse(int x, int y) {
        if (dryRun) record("fare (" + x + ", " + y + ")");
        else {
            sent("fare (" + x + ", " + y + ")");
            real.moveMouse(x, y);
        }
    }

    @Override
    public void pressLeftMouse() {
        if (dryRun) record("sol tuş bas");
        else {
            sent("sol tuş bas");
            real.pressLeftMouse();
        }
    }

    @Override
    public void releaseLeftMouse() {
        if (dryRun) record("sol tuş bırak");
        else {
            sent("sol tuş bırak");
            real.releaseLeftMouse();
        }
    }

    @Override
    public void leftClick(int x, int y) {
        if (dryRun) record("sol tık (" + x + ", " + y + ")");
        else {
            sent("sol tık (" + x + ", " + y + ")");
            real.leftClick(x, y);
        }
    }

    @Override
    public void pressRightMouse() {
        if (dryRun) record("sağ tuş bas");
        else {
            sent("sağ tuş bas");
            real.pressRightMouse();
        }
    }

    @Override
    public void releaseRightMouse() {
        if (dryRun) record("sağ tuş bırak");
        else {
            sent("sağ tuş bırak");
            real.releaseRightMouse();
        }
    }

    @Override
    public void rightClick(int x, int y) {
        if (dryRun) record("sağ tık (" + x + ", " + y + ")");
        else {
            sent("sağ tık (" + x + ", " + y + ")");
            real.rightClick(x, y);
        }
    }
}
