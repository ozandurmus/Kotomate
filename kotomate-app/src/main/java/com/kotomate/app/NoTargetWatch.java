package com.kotomate.app;

/**
 * Farm watchdog: when farming only attacks a recognised mob and no mob has been recognised for the configured number
 * of seconds, the character has probably wandered off, the mobs are gone or the camera moved. Fires once until
 * {@link #reset()}.
 */
public final class NoTargetWatch {
    private long lastSeenMs = -1;
    private boolean raised;

    public synchronized void reset() {
        lastSeenMs = -1;
        raised = false;
    }

    /**
     * @param active  the watch applies right now (farm on, target match required, limit set, bot running)
     * @param matched an enabled mob was recognised in this frame
     * @return true exactly once when no mob was seen for {@code seconds}
     */
    public synchronized boolean feed(long nowMs, boolean active, boolean matched, int seconds) {
        if (!active || seconds <= 0) {
            lastSeenMs = -1;
            return false;
        }
        if (matched || lastSeenMs < 0) {
            lastSeenMs = nowMs;
            if (matched) raised = false;
            return false;
        }
        if (!raised && nowMs - lastSeenMs >= seconds * 1000L) {
            raised = true;
            return true;
        }
        return false;
    }
}
