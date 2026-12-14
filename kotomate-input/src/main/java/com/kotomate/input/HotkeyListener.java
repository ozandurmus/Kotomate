package com.kotomate.input;

public interface HotkeyListener extends AutoCloseable {
    void register(KeyCode key, Runnable callback);

    /** Registers Alt + {@code key}. Listeners without modifier support ignore it. */
    default void registerAlt(KeyCode key, Runnable callback) {
    }

    /** Registers a mouse side button: 4 = X1 (back), 5 = X2 (forward). Listeners without mouse support ignore it. */
    default void registerMouse(int button, Runnable callback) {
    }

    @Override
    void close();
}
