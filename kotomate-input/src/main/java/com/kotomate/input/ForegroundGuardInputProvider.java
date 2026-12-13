package com.kotomate.input;

import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Sends a key press or click only while the game window is in front, so input never lands in Kotomate, a browser or
 * a chat window. Releases always go through (a key must never stay held). When the front window cannot be determined
 * (no game window found, not Windows), input goes through as before and this is reported once.
 */
public final class ForegroundGuardInputProvider implements InputProvider {
    /** Gap between two "blocked" reports. */
    static final long REPORT_EVERY_MS = 5000;

    private final InputProvider real;
    private final Supplier<Boolean> gameInFront;
    private final Consumer<String> report;
    private volatile long lastReportMs = Long.MIN_VALUE;
    private volatile boolean unknownReported;

    /**
     * @param gameInFront TRUE / FALSE, or null when unknown
     * @param report      receives a short Turkish note when input is held back
     */
    public ForegroundGuardInputProvider(InputProvider real, Supplier<Boolean> gameInFront, Consumer<String> report) {
        if (real == null) throw new IllegalArgumentException("real must not be null");
        this.real = real;
        this.gameInFront = gameInFront != null ? gameInFront : () -> null;
        this.report = report != null ? report : s -> { };
    }

    private boolean allowed() {
        Boolean front;
        try {
            front = gameInFront.get();
        } catch (RuntimeException e) {
            front = null;
        }
        if (front == null) {
            if (!unknownReported) {
                unknownReported = true;
                report.accept("Oyun penceresi bulunamadı; ön plan kontrolü yapılamıyor, tuşlar yine gönderiliyor");
            }
            return true;
        }
        if (front) return true;
        long now = System.currentTimeMillis();
        if (lastReportMs == Long.MIN_VALUE || now - lastReportMs >= REPORT_EVERY_MS) {
            lastReportMs = now;
            report.accept("Oyun penceresi önde değil; tuş/tıklama gönderilmedi");
        }
        return false;
    }

    @Override
    public void pressKey(KeyCode key) {
        if (allowed()) real.pressKey(key);
    }

    @Override
    public void releaseKey(KeyCode key) {
        real.releaseKey(key);
    }

    @Override
    public void releaseAll() {
        real.releaseAll();
    }

    @Override
    public void tap(KeyCode key) {
        if (allowed()) real.tap(key);
    }

    @Override
    public void moveMouse(int x, int y) {
        if (allowed()) real.moveMouse(x, y);
    }

    @Override
    public void pressLeftMouse() {
        if (allowed()) real.pressLeftMouse();
    }

    @Override
    public void releaseLeftMouse() {
        real.releaseLeftMouse();
    }

    @Override
    public void leftClick(int x, int y) {
        if (allowed()) real.leftClick(x, y);
    }

    @Override
    public void pressRightMouse() {
        if (allowed()) real.pressRightMouse();
    }

    @Override
    public void releaseRightMouse() {
        real.releaseRightMouse();
    }

    @Override
    public void rightClick(int x, int y) {
        if (allowed()) real.rightClick(x, y);
    }
}
