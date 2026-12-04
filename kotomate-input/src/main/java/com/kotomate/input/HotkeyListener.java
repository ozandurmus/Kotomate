package com.kotomate.input;

public interface HotkeyListener extends AutoCloseable {
    void register(KeyCode key, Runnable callback);

    @Override
    void close();
}
