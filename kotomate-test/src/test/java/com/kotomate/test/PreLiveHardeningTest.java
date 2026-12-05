package com.kotomate.test;

import com.kotomate.app.AppContext;
import com.kotomate.core.action.Action;
import com.kotomate.core.action.ActionQueue;
import com.kotomate.core.config.BarSpec;
import com.kotomate.core.config.ProfileConfig;
import com.kotomate.core.config.ProfileConfig.FarmConfig;
import com.kotomate.core.config.ProfileConfig.Profile;
import com.kotomate.core.config.ProfileConfig.SkillSlot;
import com.kotomate.core.config.ProfileConfig.TpConfig;
import com.kotomate.core.event.Event;
import com.kotomate.core.fsm.FSMState;
import com.kotomate.core.snapshot.Snapshot;
import com.kotomate.input.HotkeyListener;
import com.kotomate.input.InputProvider;
import com.kotomate.input.KeyCode;
import com.kotomate.modules.MageFarmComboModule;
import com.kotomate.vision.ScreenCaptureSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** Safety and diagnostics added before the first live game test. */
class PreLiveHardeningTest {

    @TempDir
    Path dir;
    private String oldProfile;
    private String oldTemplates;

    private static final class Rec implements InputProvider {
        final List<String> events = new ArrayList<>();

        @Override public void pressKey(KeyCode key) { events.add("press:" + key); }
        @Override public void releaseKey(KeyCode key) { events.add("release:" + key); }
        @Override public void releaseAll() { events.add("releaseAll"); }
        @Override public void moveMouse(int x, int y) { }
        @Override public void pressLeftMouse() { }
        @Override public void releaseLeftMouse() { }
    }

    private static final HotkeyListener NOOP = new HotkeyListener() {
        @Override public void register(KeyCode key, Runnable callback) { }
        @Override public void close() { }
    };

    @BeforeEach
    void isolateUserFiles() {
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

    private AppContext context(Rec rec) {
        byte[] px = new byte[8 * 8 * 3];
        for (int i = 0; i < px.length; i += 3) px[i] = (byte) 255; // pure red frame
        return new AppContext(rec, NOOP, new MockCaptureSource(8, 8, px));
    }

    private static Profile withBars(Profile p, BarSpec hp, BarSpec mp) {
        return new Profile(p.mainSkillBar(), hp, mp, p.hpPot(), p.mpPot(), p.critGuardEnabled(),
                p.critThreshold(), p.critAction(), p.farm(), p.tp());
    }

    @Test
    void defaultProfileKeepsFarmOff() {
        assertFalse(ProfileConfig.defaultProfile().farm().enabled());
    }

    @Test
    void preflightBlocksUncalibratedBarsAndClearsAfterCalibration() {
        AppContext ctx = context(new Rec());
        List<String> issues = ctx.preflightIssues();
        assertEquals(2, issues.size(), issues.toString());
        assertTrue(issues.get(0).startsWith("HP"));
        assertTrue(issues.get(1).startsWith("MP"));

        Profile p = ctx.profile();
        ctx.updateProfile(withBars(p, new BarSpec("hp", 0, 0, 4, 2, 340, 20, 0.35, 0.25),
                new BarSpec("mp", 0, 4, 4, 2, 200, 250, 0.35, 0.25)));
        assertEquals(List.of(), ctx.preflightIssues());
    }

    @Test
    void preflightFlagsTpWithoutChatRegion() {
        AppContext ctx = context(new Rec());
        Profile p = ctx.profile();
        TpConfig t = p.tp();
        ctx.updateProfile(new Profile(p.mainSkillBar(), p.hpBar(), p.mpBar(), p.hpPot(), p.mpPot(),
                p.critGuardEnabled(), p.critThreshold(), p.critAction(), p.farm(),
                new TpConfig(true, t.tpBarKey(), t.tpSlotKey(), t.returnToMainBar(), t.cooldownMs(),
                        t.triggerWords(), null, t.members())));
        assertTrue(ctx.preflightIssues().stream().anyMatch(s -> s.contains("chat bölgesi")));
    }

    @Test
    void stopClearsQueueReleasesKeysAndReturnsToIdle() {
        Rec rec = new Rec();
        AppContext ctx = context(rec);
        ctx.fsm().transition(new Event.RunRequested());
        ctx.actionQueue().offer(new Action("a", 1, () -> { }));
        ctx.stop();
        assertEquals(FSMState.IDLE, ctx.fsm().current());
        assertTrue(ctx.actionQueue().isEmpty());
        assertTrue(rec.events.contains("releaseAll"));
    }

    @Test
    void previewBarsReadsCalibratedRegionOnly() {
        AppContext ctx = context(new Rec());
        List<AppContext.BarPreview> before = ctx.previewBars();
        assertEquals(2, before.size());
        assertFalse(before.get(0).calibrated());

        Profile p = ctx.profile();
        ctx.updateProfile(withBars(p, new BarSpec("hp", 0, 0, 4, 2, 340, 20, 0.35, 0.25), p.mpBar()));
        AppContext.BarPreview hp = ctx.previewBars().get(0);
        assertTrue(hp.calibrated());
        assertNotNull(hp.crop());
        assertEquals(4, hp.crop().width());
        assertEquals(1.0, hp.ratio(), 1e-9);
    }

    @Test
    void toRgbUnpacksIntPixels() {
        byte[] out = ScreenCaptureSource.toRgb(new int[] {0xFF102030, 0x00FFFFFF}, 2);
        assertArrayEquals(new byte[] {0x10, 0x20, 0x30, (byte) 0xFF, (byte) 0xFF, (byte) 0xFF}, out);
    }

    @Test
    void fullQueueDoesNotConsumeSkillCooldown() {
        FarmConfig cfg = new FarmConfig(true, false, 300, 0, false, null,
                List.of(new SkillSlot("Meteor", "F1", "DIGIT_4", 60_000, true)), List.of(), List.of(), false);
        MageFarmComboModule m = new MageFarmComboModule(new Rec(), () -> cfg, () -> KeyCode.F1, 10);
        ActionQueue q = new ActionQueue(1);
        q.offer(new Action("blocker", 1, () -> { }));

        m.evaluate(snap(1000), q);
        assertEquals(1, q.size());
        assertFalse(q.contains("farm-skill-Meteor"));

        q.clear();
        m.evaluate(snap(1100), q);
        assertTrue(q.contains("farm-skill-Meteor"));
    }

    private static Snapshot snap(long ts) {
        return new Snapshot(ts, 0, 10, 10, FSMState.MONITORING, Map.of("hp", 1.0), null, null, 0);
    }
}
