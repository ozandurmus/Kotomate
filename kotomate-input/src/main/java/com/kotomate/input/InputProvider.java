package com.kotomate.input;

public interface InputProvider {
    void pressKey(KeyCode key);

    void releaseKey(KeyCode key);

    default void tap(KeyCode key) {
        pressKey(key);
        releaseKey(key);
    }
}
