package com.kotomate.test;

import com.kotomate.app.AppContext;
import com.kotomate.app.CalibrationDialog.CapturedSelection;
import com.kotomate.core.config.BarSpec;
import com.kotomate.core.config.ProfileConfig;
import com.kotomate.input.HotkeyListener;
import com.kotomate.input.InputProvider;
import com.kotomate.input.KeyCode;
import com.kotomate.vision.CapturedFrame;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class Wave4AppIntegrationTest {

    @TempDir
    Path tmp;

    private String oldProfile;
    private String oldTemplates;

    @BeforeEach
    void setProps() {
        oldProfile = System.getProperty("kotomate.profile.path");
        oldTemplates = System.getProperty("kotomate.templates.dir");
        System.setProperty("kotomate.profile.path", tmp.resolve("profile.properties").toString());
        System.setProperty("kotomate.templates.dir", tmp.resolve("templates").toString());
    }

    @AfterEach
    void restoreProps() {
        restore("kotomate.profile.path", oldProfile);
        restore("kotomate.templates.dir", oldTemplates);
    }

    private static void restore(String key, String value) {
        if (value == null) System.clearProperty(key);
        else System.setProperty(key, value);
    }

    private static AppContext newContext() {
        InputProvider input = new InputProvider() {
            @Override public void pressKey(KeyCode key) { }
            @Override public void releaseKey(KeyCode key) { }
        };
        HotkeyListener noop = new HotkeyListener() {
            @Override public void register(KeyCode key, Runnable callback) { }
            @Override public void close() { }
        };
        return new AppContext(input, noop, new MockCaptureSource(8, 8, new byte[8 * 8 * 3]));
    }

    private static CapturedFrame solid(int w, int h, int r, int g, int b) {
        byte[] px = new byte[w * h * 3];
        for (int i = 0; i < w * h; i++) {
            px[i * 3] = (byte) r;
            px[i * 3 + 1] = (byte) g;
            px[i * 3 + 2] = (byte) b;
        }
        return new CapturedFrame(w, h, 1L, px);
    }

    @Test
    void barCalibrationLearnsColorAndPersistsProfile() throws Exception {
        AppContext ctx = newContext();
        CapturedFrame crop = solid(60, 8, 220, 20, 20);

        ctx.onBarCalibrated("hp", new CapturedSelection("hp", 120, 44, 60, 8, crop));

        BarSpec hp = ctx.profile().hpBar();
        assertEquals(120, hp.x());
        assertEquals(44, hp.y());
        assertEquals(60, hp.width());
        assertEquals(8, hp.height());
        assertTrue(hp.contains(0.0, 0.9, 0.86), "learned filter must accept the red bar colour");
        assertFalse(hp.contains(120.0, 0.9, 0.86), "learned filter must reject green");
        assertEquals(hp, ctx.barSpecs().get(0));
        assertTrue(Files.exists(tmp.resolve("templates").resolve("bar_hp.png")));

        ProfileConfig.Profile reloaded = ProfileConfig.load();
        assertEquals(hp.x(), reloaded.hpBar().x());
        assertEquals(hp.hueMin(), reloaded.hpBar().hueMin(), 1e-6);
    }

    @Test
    void mobCalibrationAddsMultipleMobsAndUnionsRegion() throws Exception {
        AppContext ctx = newContext();

        ctx.onMobCalibrated(new CapturedSelection("Apostle", 300, 100, 80, 14, solid(80, 14, 200, 200, 40)));
        ctx.onMobCalibrated(new CapturedSelection("Dark Stone", 500, 200, 70, 12, solid(70, 12, 40, 200, 200)));

        var farm = ctx.profile().farm();
        assertEquals(2, farm.mobs().size());
        assertEquals("mob_apostle", farm.mobs().get(0).templateName());
        assertEquals("mob_dark_stone", farm.mobs().get(1).templateName());
        assertEquals(2, ctx.mobRefs().size());
        // union of (260,60,160x94) and (460,160,150x92)
        assertEquals(new ProfileConfig.Rect(260, 60, 350, 192), farm.targetRegion());
        assertTrue(Files.exists(tmp.resolve("templates").resolve("mob_apostle.png")));
        assertTrue(Files.exists(tmp.resolve("templates").resolve("mob_dark_stone.png")));

        ProfileConfig.Profile reloaded = ProfileConfig.load();
        assertEquals(2, reloaded.farm().mobs().size());
        assertEquals(farm.targetRegion(), reloaded.farm().targetRegion());

        // A fresh context reloads the saved mob templates from disk.
        assertEquals(2, newContext().mobRefs().size());

        ctx.removeMob("mob_apostle");
        assertEquals(1, ctx.profile().farm().mobs().size());
        assertEquals(1, ctx.mobRefs().size());
        assertEquals(1, ProfileConfig.load().farm().mobs().size());
    }
}
