package com.kotomate.input;

public interface HotkeyListener extends AutoCloseable {
    void register(KeyCode key, Runnable callback);

    /** Registers Alt + {@code key}. Listeners without modifier support ignore it. */
    default void registerAlt(KeyCode key, Runnable callback) {
    }

    @Override
    void close();
}
