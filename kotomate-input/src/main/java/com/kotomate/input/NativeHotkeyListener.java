package com.kotomate.input;

import com.github.kwhat.jnativehook.GlobalScreen;
import com.github.kwhat.jnativehook.NativeHookException;
import com.github.kwhat.jnativehook.keyboard.NativeKeyEvent;
import com.github.kwhat.jnativehook.keyboard.NativeKeyListener;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Listen-only global hotkey listener (never posts native events). Safe no-op if the hook is unavailable. */
public final class NativeHotkeyListener implements HotkeyListener, NativeKeyListener {
    private static final int ALT_MASK = NativeKeyEvent.ALT_L_MASK | NativeKeyEvent.ALT_R_MASK;
    private final Map<Integer, Runnable> callbacks = new ConcurrentHashMap<>();
    private final Map<Integer, Runnable> altCallbacks = new ConcurrentHashMap<>();
    private boolean registeredHook;
    private boolean listening;
    private boolean closed;

    public NativeHotkeyListener() {
        try {
            if (!GlobalScreen.isNativeHookRegistered()) {
                GlobalScreen.registerNativeHook();
                registeredHook = true;
            }
            GlobalScreen.addNativeKeyListener(this);
            listening = true;
        } catch (NativeHookException | UnsatisfiedLinkError | RuntimeException e) {
            System.err.println("WARN: global hotkey unavailable, continuing without it: " + e);
            if (registeredHook) {
                try {
                    GlobalScreen.unregisterNativeHook();
                } catch (NativeHookException | UnsatisfiedLinkError | RuntimeException ignored) {
                    // best effort
                }
                registeredHook = false;
            }
        }
    }

    @Override
    public void register(KeyCode key, Runnable callback) {
        if (key == null) throw new IllegalArgumentException("key must not be null");
        if (callback == null) throw new IllegalArgumentException("callback must not be null");
        callbacks.put(key.nativeKey(), callback);
    }

    @Override
    public void registerAlt(KeyCode key, Runnable callback) {
        if (key == null) throw new IllegalArgumentException("key must not be null");
        if (callback == null) throw new IllegalArgumentException("callback must not be null");
        altCallbacks.put(key.nativeKey(), callback);
    }

    @Override
    public void nativeKeyPressed(NativeKeyEvent event) {
        if ((event.getModifiers() & ALT_MASK) != 0) {
            Runnable alt = altCallbacks.get(event.getKeyCode());
            if (alt != null) {
                Thread.ofVirtual().name("HotkeyCallback").start(alt);
                return;
            }
        }
        Runnable callback = callbacks.get(event.getKeyCode());
        if (callback != null) {
            Thread.ofVirtual().name("HotkeyCallback").start(callback);
        }
    }

    @Override
    public synchronized void close() {
        if (closed) return;
        closed = true;
        callbacks.clear();
        altCallbacks.clear();
        try {
            if (listening) GlobalScreen.removeNativeKeyListener(this);
            if (registeredHook) GlobalScreen.unregisterNativeHook();
        } catch (NativeHookException | UnsatisfiedLinkError | RuntimeException e) {
            System.err.println("WARN: hotkey listener close failed: " + e);
        }
    }
}
