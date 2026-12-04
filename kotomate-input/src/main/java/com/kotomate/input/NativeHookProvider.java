package com.kotomate.input;

import com.github.kwhat.jnativehook.GlobalScreen;
import com.github.kwhat.jnativehook.NativeHookException;
import com.github.kwhat.jnativehook.keyboard.NativeKeyEvent;

public final class NativeHookProvider implements InputProvider, AutoCloseable {
    private final boolean registered;

    public NativeHookProvider() {
        if (GlobalScreen.isNativeHookRegistered()) {
            registered = false;
            return;
        }
        try {
            GlobalScreen.registerNativeHook();
            registered = true;
        } catch (NativeHookException e) {
            throw new IllegalStateException("native hook kaydedilemedi", e);
        }
    }

    @Override
    public void pressKey(KeyCode key) {
        if (key == null) throw new IllegalArgumentException("key must not be null");
        GlobalScreen.postNativeEvent(
                new NativeKeyEvent(NativeKeyEvent.NATIVE_KEY_PRESSED, 0, 0, key.nativeKey(), '\0'));
    }

    @Override
    public void releaseKey(KeyCode key) {
        if (key == null) throw new IllegalArgumentException("key must not be null");
        GlobalScreen.postNativeEvent(
                new NativeKeyEvent(NativeKeyEvent.NATIVE_KEY_RELEASED, 0, 0, key.nativeKey(), '\0'));
    }

    @Override
    public void close() {
        if (registered) {
            try {
                GlobalScreen.unregisterNativeHook();
            } catch (NativeHookException e) {
                throw new IllegalStateException("native hook serbest bırakılamadı", e);
            }
        }
    }
}
