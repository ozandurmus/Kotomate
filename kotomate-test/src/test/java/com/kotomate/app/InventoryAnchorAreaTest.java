package com.kotomate.app;

import com.kotomate.core.config.ProfileConfig.Point2D;
import com.kotomate.input.HotkeyListener;
import com.kotomate.input.InputProvider;
import com.kotomate.input.KeyCode;
import com.kotomate.test.MockCaptureSource;
import com.kotomate.vision.CapturedFrame;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/** The inventory anchor is learned from a framed area (e.g. the window's X and its surroundings), not one icon. */
class InventoryAnchorAreaTest {
    @TempDir
    Path dir;
    private String oldProfile;
    private String oldTemplates;

    @BeforeEach
    void isolate() {
        oldProfile = System.getProperty("kotomate.profile.path");
        oldTemplates = System.getProperty("kotomate.templates.dir");
        System.setProperty("kotomate.profile.path", dir.resolve("profile.properties").toString());
        System.setProperty("kotomate.templates.dir", dir.resolve("templates").toString());
    }

    @AfterEach
    void restore() {
        restore("kotomate.profile.path", oldProfile);
        restore("kotomate.templates.dir", oldTemplates);
    }

    private static void restore(String key, String value) {
        if (value == null) System.clearProperty(key);
        else System.setProperty(key, value);
    }

    private static final class NoInput implements InputProvider {
        @Override public void pressKey(KeyCode key) { }
        @Override public void releaseKey(KeyCode key) { }
        @Override public void moveMouse(int x, int y) { }
    }

    private static HotkeyListener noHotkeys() {
        return new HotkeyListener() {
            @Override public void register(KeyCode key, Runnable callback) { }
            @Override public void close() { }
        };
    }

    /** 64x36 frame with a busy pattern: the "open inventory". */
    private static byte[] pattern() {
        byte[] px = new byte[64 * 36 * 3];
        for (int i = 0; i < px.length; i++) px[i] = (byte) ((i * 37) % 251);
        return px;
    }

    @Test
    void anAreaIsLearnedAndTellsOpenFromClosed() {
        AppContext ctx = new AppContext(new NoInput(), noHotkeys(), new MockCaptureSource(64, 36, pattern()));
        String msg = ctx.onInventoryAnchorArea(10, 5, 21, 13);
        assertEquals("Envanter referansı: 20x12", msg);
        assertEquals(new Point2D(20, 11), ctx.profile().inventoryAnchor(), "the anchor point is the area's centre");
        assertEquals(20, ctx.inventoryAnchorSample().width());
        assertEquals(12, ctx.inventoryAnchorSample().height());
        assertTrue(ctx.inventoryOpen(new CapturedFrame(64, 36, 1L, pattern())), "same picture: open");
        assertFalse(ctx.inventoryOpen(new CapturedFrame(64, 36, 1L, new byte[64 * 36 * 3])), "other: closed");
        assertTrue(ctx.inventoryAnchorReady());
    }

    @Test
    void aTooSmallOrOffScreenAreaIsRefused() {
        AppContext ctx = new AppContext(new NoInput(), noHotkeys(), new MockCaptureSource(64, 36, pattern()));
        assertEquals("Alan çok küçük", ctx.onInventoryAnchorArea(10, 5, 4, 30));
        assertEquals("Alan ekran dışında, tekrar deneyin", ctx.onInventoryAnchorArea(50, 20, 40, 30));
        assertNull(ctx.profile().inventoryAnchor());
    }
}
