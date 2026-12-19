package com.kotomate.app;

import com.kotomate.input.HotkeyListener;
import com.kotomate.input.InputProvider;
import com.kotomate.input.KeyCode;
import com.kotomate.test.MockCaptureSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/** The start / stop and emergency stop keys are chosen by the user (F10 / F12 by default). */
class StartStopKeyTest {
    @TempDir
    Path dir;
    private final Map<String, String> old = new HashMap<>();

    @BeforeEach
    void isolate() {
        set("kotomate.profile.path", dir.resolve("profile.properties").toString());
        set("kotomate.templates.dir", dir.resolve("templates").toString());
        set("kotomate.hotkeys.path", dir.resolve("hotkeys.properties").toString());
    }

    private void set(String key, String value) {
        old.put(key, System.getProperty(key));
        System.setProperty(key, value);
    }

    @AfterEach
    void restore() {
        old.forEach((k, v) -> {
            if (v == null) System.clearProperty(k);
            else System.setProperty(k, v);
        });
    }

    private static final class NoInput implements InputProvider {
        @Override public void pressKey(KeyCode key) { }
        @Override public void releaseKey(KeyCode key) { }
        @Override public void moveMouse(int x, int y) { }
    }

    /** Remembers the callbacks so a key press can be played back. */
    private static final class Keys implements HotkeyListener {
        final Map<KeyCode, Runnable> plain = new HashMap<>();

        @Override public void register(KeyCode key, Runnable callback) { plain.put(key, callback); }
        @Override public void close() { }
    }

    @Test
    void keysDefaultToF10AndF12AndCanBeChanged() throws Exception {
        Keys keys = new Keys();
        AppContext ctx = new AppContext(new NoInput(), keys, new MockCaptureSource(8, 8, new byte[8 * 8 * 3]));
        AtomicInteger starts = new AtomicInteger();
        ctx.setStartAction(starts::incrementAndGet);
        assertEquals("F10", ctx.startHotkey().toString());
        assertEquals("F12", ctx.stopHotkey().toString());
        keys.plain.get(KeyCode.F10).run();
        assertEquals(1, starts.get());

        assertEquals("Başlat / Durdur tuşu: F9", ctx.setStartStopKey(true, "f9"));
        keys.plain.get(KeyCode.F9).run();
        keys.plain.get(KeyCode.F10).run(); // the old key does nothing now
        assertEquals(2, starts.get());
        assertTrue(Files.readString(dir.resolve("hotkeys.properties")).contains("BASLAT=F9"));

        assertEquals("Başlat ve Duraklat aynı tuş olamaz", ctx.setStartStopKey(false, "F9"));
        assertTrue(ctx.setStartStopKey(false, "Q?").startsWith("Tuş anlaşılmadı"));
        assertEquals("F12", ctx.stopHotkey().toString());

        // A new start reads the saved key.
        AppContext again = new AppContext(new NoInput(), new Keys(), new MockCaptureSource(8, 8, new byte[64 * 3]));
        assertEquals("F9", again.startHotkey().toString());
    }
}
