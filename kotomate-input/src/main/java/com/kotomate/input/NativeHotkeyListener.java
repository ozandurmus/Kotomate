package com.kotomate.input;

import com.github.kwhat.jnativehook.GlobalScreen;
import com.github.kwhat.jnativehook.NativeHookException;
import com.github.kwhat.jnativehook.keyboard.NativeKeyEvent;
import com.github.kwhat.jnativehook.keyboard.NativeKeyListener;
import com.github.kwhat.jnativehook.mouse.NativeMouseEvent;
import com.github.kwhat.jnativehook.mouse.NativeMouseListener;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Listen-only global hotkey listener (never posts native events). Safe no-op if the hook is unavailable. */
public final class NativeHotkeyListener implements HotkeyListener, NativeKeyListener, NativeMouseListener {
    private static final int ALT_MASK = NativeKeyEvent.ALT_L_MASK | NativeKeyEvent.ALT_R_MASK;
    private final Map<Integer, Runnable> callbacks = new ConcurrentHashMap<>();
    private final Map<Integer, Runnable> altCallbacks = new ConcurrentHashMap<>();
    private final Map<Integer, Runnable> mouseCallbacks = new ConcurrentHashMap<>();
    private boolean listeningMouse;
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
    public synchronized void registerMouse(int button, Runnable callback) {
        if (callback == null) throw new IllegalArgumentException("callback must not be null");
        if (button != NativeMouseEvent.BUTTON4 && button != NativeMouseEvent.BUTTON5) {
            throw new IllegalArgumentException("only the side buttons (4, 5) can be hotkeys");
        }
        mouseCallbacks.put(button, callback);
        // The mouse hook is added only when a mouse hotkey is used, so plain clicks cost nothing otherwise.
        if (listening && !listeningMouse && !closed) {
            try {
                GlobalScreen.addNativeMouseListener(this);
                listeningMouse = true;
            } catch (RuntimeException e) {
                System.err.println("WARN: mouse hotkey unavailable: " + e);
            }
        }
    }

    @Override
    public void nativeMousePressed(NativeMouseEvent event) {
        Runnable callback = mouseCallbacks.get(event.getButton());
        if (callback != null) Thread.ofVirtual().name("HotkeyCallback").start(callback);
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
        mouseCallbacks.clear();
        try {
            if (listeningMouse) GlobalScreen.removeNativeMouseListener(this);
            if (listening) GlobalScreen.removeNativeKeyListener(this);
            if (registeredHook) GlobalScreen.unregisterNativeHook();
        } catch (NativeHookException | UnsatisfiedLinkError | RuntimeException e) {
            System.err.println("WARN: hotkey listener close failed: " + e);
        }
    }
}
