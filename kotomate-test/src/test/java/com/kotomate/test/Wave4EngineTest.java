package com.kotomate.test;

import com.kotomate.core.action.Action;
import com.kotomate.core.action.ActionQueue;
import com.kotomate.core.config.BarSpec;
import com.kotomate.core.config.ProfileConfig;
import com.kotomate.core.config.ProfileConfig.FarmConfig;
import com.kotomate.core.config.ProfileConfig.MobTarget;
import com.kotomate.core.config.ProfileConfig.Rect;
import com.kotomate.core.config.ProfileConfig.SkillSlot;
import com.kotomate.core.fsm.FSMState;
import com.kotomate.core.snapshot.Snapshot;
import com.kotomate.input.InputProvider;
import com.kotomate.input.KeyCode;
import com.kotomate.modules.MageFarmComboModule;
import com.kotomate.modules.PotionModule;
import com.kotomate.vision.BarColorLearner;
import com.kotomate.vision.BarReader;
import com.kotomate.vision.CapturedFrame;
import com.kotomate.vision.TemplateRef;
import com.kotomate.vision.VisionEngine;
import com.kotomate.vision.VisionResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class Wave4EngineTest {

    private static final class RecordingInput implements InputProvider {
        final List<KeyCode> taps = new ArrayList<>();

        @Override
        public void pressKey(KeyCode key) {
            taps.add(key);
        }

        @Override
        public void releaseKey(KeyCode key) {
        }
    }

    private static void fill(byte[] px, int w, int x0, int y0, int fw, int fh, int r, int g, int b) {
        for (int y = y0; y < y0 + fh; y++) {
            for (int x = x0; x < x0 + fw; x++) {
                int o = (y * w + x) * 3;
                px[o] = (byte) r;
                px[o + 1] = (byte) g;
                px[o + 2] = (byte) b;
            }
        }
    }

    private static Snapshot snap(long ts, double hp, String template) {
        return new Snapshot(ts, 0, 10, 10, FSMState.IDLE, Map.of("hp", hp), null, template, 0);
    }

    private static List<Action> drain(ActionQueue q) {
        List<Action> out = new ArrayList<>();
        Action a;
        while ((a = q.poll()) != null) out.add(a);
        return out;
    }

    // ---- ProfileConfig ----

    private static ProfileConfig.Profile customProfile() {
        ProfileConfig.Profile d = ProfileConfig.defaultProfile();
        FarmConfig farm = new FarmConfig(true, false, 250, 777, true, new Rect(5, 6, 70, 80),
                List.of(new SkillSlot("Nova = x", "F2", "DIGIT_5", 12345, false)),
                List.of(new MobTarget("Apostle", "mob_apostle", true), new MobTarget("Deruvish", "mob_deruvish", false)));
        return new ProfileConfig.Profile("F3", new BarSpec("hp", 1, 2, 30, 4, 350.5, 12.25, 0.4, 0.3), d.mpBar(),
                d.hpPot(), new ProfileConfig.PotConfig(false, "F4", "DIGIT_7", 0.55, 900, false),
                false, 0.15, "stop", farm);
    }

    @Test
    void defaultProfileMatchesContract() {
        ProfileConfig.Profile p = ProfileConfig.defaultProfile();
        assertEquals("F1", p.mainSkillBar());
        assertEquals(4, p.farm().skills().size());
        assertEquals(0.65, p.hpPot().threshold());
        assertNull(p.farm().targetRegion());
    }

    @Test
    void missingFileReturnsDefault(@TempDir Path dir) throws Exception {
        assertEquals(ProfileConfig.defaultProfile(), ProfileConfig.load(dir.resolve("nope.properties")));
    }

    @Test
    void saveLoadRoundtrip(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("sub").resolve("profile.properties");
        ProfileConfig.Profile p = customProfile();
        ProfileConfig.save(p, file);
        assertEquals(p, ProfileConfig.load(file));
    }

    @Test
    void saveLoadRoundtripUnderTurkishLocale(@TempDir Path dir) throws Exception {
        Locale old = Locale.getDefault();
        Locale.setDefault(Locale.forLanguageTag("tr-TR"));
        try {
            Path file = dir.resolve("tr.properties");
            ProfileConfig.Profile p = customProfile();
            ProfileConfig.save(p, file);
            assertEquals(p, ProfileConfig.load(file));
            assertEquals(ProfileConfig.defaultProfile(), roundtripDefault(dir));
        } finally {
            Locale.setDefault(old);
        }
    }

    private static ProfileConfig.Profile roundtripDefault(Path dir) throws Exception {
        Path f = dir.resolve("default.properties");
        ProfileConfig.save(ProfileConfig.defaultProfile(), f);
        return ProfileConfig.load(f);
    }

    @Test
    void defaultPathHonoursSystemProperty() {
        String old = System.getProperty("kotomate.profile.path");
        System.setProperty("kotomate.profile.path", "/tmp/x/profile.properties");
        try {
            assertEquals(Path.of("/tmp/x/profile.properties"), ProfileConfig.defaultPath());
        } finally {
            if (old == null) System.clearProperty("kotomate.profile.path");
            else System.setProperty("kotomate.profile.path", old);
        }
    }

    // ---- BarColorLearner ----

    private static CapturedFrame halfBar(int w, int h, int filledCols, int r, int g, int b) {
        byte[] px = new byte[w * h * 3];
        fill(px, w, 0, 0, w, h, 30, 30, 30);
        fill(px, w, 0, 0, filledCols, h, r, g, b);
        return new CapturedFrame(w, h, 1L, px);
    }

    @Test
    void learnsRedBarWithWrapAroundHue() {
        // Alternate reddish pixels either side of hue 0 (hue ~ +/-10 degrees)
        int w = 20, h = 4;
        byte[] px = new byte[w * h * 3];
        fill(px, w, 0, 0, w, h, 30, 30, 30);
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < 10; x++) {
                boolean up = (x % 2 == 0);
                fill(px, w, x, y, 1, 1, 220, up ? 40 : 20, up ? 20 : 40);
            }
        }
        CapturedFrame crop = new CapturedFrame(w, h, 1L, px);
        BarSpec placed = BarColorLearner.learn("hp", 10, 15, crop);
        assertEquals(10, placed.x());
        assertEquals(15, placed.y());
        BarSpec spec = BarColorLearner.learn("hp", 0, 0, crop);
        assertEquals(w, spec.width());
        assertEquals(h, spec.height());
        assertTrue(spec.hueMin() > spec.hueMax(), "red range must wrap around 0/360");
        assertTrue(spec.contains(5, 0.8, 0.8));
        assertTrue(spec.contains(355, 0.8, 0.8));
        assertFalse(spec.contains(180, 0.8, 0.8));
        assertEquals(0.5, new BarReader().read(crop, spec), 0.001);
    }

    @Test
    void learnsHalfFilledRedBarReadsHalf() {
        CapturedFrame crop = halfBar(20, 4, 10, 220, 20, 20);
        BarSpec spec = BarColorLearner.learn("hp", 0, 0, crop);
        assertEquals(0.5, new BarReader().read(crop, spec), 0.001);
    }

    @Test
    void learnsBlueBar() {
        CapturedFrame crop = halfBar(20, 4, 15, 20, 40, 220);
        BarSpec spec = BarColorLearner.learn("mp", 0, 0, crop);
        assertTrue(spec.hueMin() < spec.hueMax());
        assertTrue(spec.contains(230, 0.8, 0.8));
        assertFalse(spec.contains(10, 0.8, 0.8));
        assertEquals(0.75, new BarReader().read(crop, spec), 0.001);
    }

    @Test
    void learnFallsBackForGrayCrop() {
        byte[] px = new byte[4 * 2 * 3];
        fill(px, 4, 0, 0, 4, 2, 100, 100, 100);
        BarSpec spec = BarColorLearner.learn("x", 0, 0, new CapturedFrame(4, 2, 0L, px));
        assertEquals(0.18, spec.satMin(), 1e-9);
    }

    /** Thin HP bar (rows 1-4, red) right above a thin MP bar (rows 6-9, blue), like the bars over the character. */
    private static CapturedFrame stackedBars(int w, int mpFilledCols) {
        int h = 11;
        byte[] px = new byte[w * h * 3];
        fill(px, w, 0, 0, w, h, 30, 30, 30);
        fill(px, w, 0, 1, w, 4, 210, 25, 25);
        fill(px, w, 0, 6, mpFilledCols, 4, 25, 60, 220);
        return new CapturedFrame(w, h, 1L, px);
    }

    @Test
    void mpCropCatchingHpBarLearnsBlueAndTrimsRows() {
        CapturedFrame crop = stackedBars(40, 40);
        BarSpec spec = BarColorLearner.learn("mp", 100, 200, crop);
        assertTrue(spec.contains(228, 0.85, 0.85), "must learn the blue MP colour, not a red/blue mix");
        assertFalse(spec.contains(0, 0.85, 0.85));
        assertEquals(206, spec.y());
        assertEquals(4, spec.height());
        CapturedFrame trimmed = crop(crop, 0, 6, 40, 4);
        assertEquals(1.0, new BarReader().read(trimmed, new BarSpec("mp", 0, 0, 40, 4,
                spec.hueMin(), spec.hueMax(), spec.satMin(), spec.valMin())), 0.001);
    }

    @Test
    void hpCropCatchingMpBarLearnsRedEvenWhenMpDominates() {
        // HP rows 1-4 only half filled, MP rows full: blue has more pixels, but the crop is named "hp".
        int w = 40, h = 11;
        byte[] px = new byte[w * h * 3];
        fill(px, w, 0, 0, w, h, 30, 30, 30);
        fill(px, w, 0, 1, 20, 4, 210, 25, 25);
        fill(px, w, 0, 5, w, 6, 25, 60, 220);
        BarSpec spec = BarColorLearner.learn("hp", 0, 0, new CapturedFrame(w, h, 1L, px));
        assertTrue(spec.contains(0, 0.85, 0.85));
        assertFalse(spec.contains(228, 0.85, 0.85));
        assertEquals(1, spec.y());
        assertEquals(4, spec.height());
    }

    private static CapturedFrame crop(CapturedFrame f, int x, int y, int w, int h) {
        byte[] out = new byte[w * h * 3];
        for (int r = 0; r < h; r++) {
            System.arraycopy(f.pixels(), ((y + r) * f.width() + x) * 3, out, r * w * 3, w * 3);
        }
        return new CapturedFrame(w, h, 1L, out);
    }

    // ---- VisionEngine.analyzeFull ----

    private static CapturedFrame noisePatch(int w, int h, long seed) {
        Random rnd = new Random(seed);
        byte[] px = new byte[w * h * 3];
        rnd.nextBytes(px);
        return new CapturedFrame(w, h, 0L, px);
    }

    private static CapturedFrame sceneWith(CapturedFrame patch, int fw, int fh, int px0, int py0) {
        byte[] px = new byte[fw * fh * 3];
        fill(px, fw, 0, 0, fw, fh, 20, 20, 20);
        for (int y = 0; y < patch.height(); y++) {
            System.arraycopy(patch.pixels(), y * patch.width() * 3, px, ((py0 + y) * fw + px0) * 3, patch.width() * 3);
        }
        return new CapturedFrame(fw, fh, 7L, px);
    }

    @Test
    void analyzeFullFindsNameplateInsideRoiAndShiftsCoordinates() {
        CapturedFrame patch = noisePatch(12, 8, 42);
        CapturedFrame scene = sceneWith(patch, 100, 80, 50, 30);
        BarSpec bar = new BarSpec("hp", 0, 0, 10, 2, 340, 20, 0.35, 0.25);
        VisionEngine engine = new VisionEngine();
        VisionResult r = engine.analyzeFull(scene, List.of(bar), List.of(new TemplateRef("mob_apostle", patch)),
                new VisionEngine.Region(40, 20, 40, 40));
        assertTrue(r.bar("hp").isPresent());
        var m = r.bestMatch("mob_apostle");
        assertTrue(m.isPresent());
        assertEquals(50, m.get().x());
        assertEquals(30, m.get().y());
    }

    @Test
    void analyzeFullReturnsEmptyWhenNameplateOutsideRoi() {
        CapturedFrame patch = noisePatch(12, 8, 42);
        CapturedFrame scene = sceneWith(patch, 100, 80, 50, 30);
        VisionResult r = new VisionEngine().analyzeFull(scene, List.of(), List.of(new TemplateRef("mob_apostle", patch)),
                new VisionEngine.Region(0, 0, 30, 30));
        assertTrue(r.templateMatches().isEmpty());
    }

    @Test
    void analyzeFullWithoutRoiScansWholeFrameAndClampsOversizedRoi() {
        CapturedFrame patch = noisePatch(12, 8, 42);
        CapturedFrame scene = sceneWith(patch, 100, 80, 50, 30);
        VisionEngine engine = new VisionEngine();
        List<TemplateRef> refs = List.of(new TemplateRef("mob_apostle", patch));
        assertTrue(engine.analyzeFull(scene, null, refs, null).bestMatch("mob_apostle").isPresent());
        assertTrue(engine.analyzeFull(scene, null, refs, new VisionEngine.Region(-10, -10, 500, 500))
                .bestMatch("mob_apostle").isPresent());
        assertTrue(engine.analyzeFull(scene, null, List.of(), null).templateMatches().isEmpty());
    }

    // ---- PotionModule bar switching ----

    @Test
    void potionSwitchesBarThenDrinksThenReturns() {
        RecordingInput in = new RecordingInput();
        PotionModule m = new PotionModule(in, "hp", 0.5, KeyCode.F2, KeyCode.DIGIT_0, KeyCode.F1, true, 1000, 20);
        ActionQueue q = new ActionQueue(8);
        m.evaluate(snap(0, 0.2, null), q);
        drain(q).forEach(a -> a.action().run());
        assertEquals(List.of(KeyCode.F2, KeyCode.DIGIT_0, KeyCode.F1), in.taps);
    }

    @Test
    void potionWithoutReturnOrSameBarJustTapsPotion() {
        RecordingInput in = new RecordingInput();
        ActionQueue q = new ActionQueue(8);
        new PotionModule(in, "hp", 0.5, KeyCode.F2, KeyCode.DIGIT_0, KeyCode.F1, false, 1000, 20)
                .evaluate(snap(0, 0.2, null), q);
        drain(q).forEach(a -> a.action().run());
        assertEquals(List.of(KeyCode.F2, KeyCode.DIGIT_0), in.taps);

        in.taps.clear();
        new PotionModule(in, "hp", 0.5, KeyCode.F1, KeyCode.DIGIT_9, KeyCode.F1, true, 1000, 20)
                .evaluate(snap(0, 0.2, null), q);
        drain(q).forEach(a -> a.action().run());
        assertEquals(List.of(KeyCode.F1, KeyCode.DIGIT_9), in.taps, "the pot bar is always selected first");

        in.taps.clear();
        new PotionModule(in, 0.5, KeyCode.DIGIT_9, 1000).evaluate(snap(0, 0.2, null), q);
        drain(q).forEach(a -> a.action().run());
        assertEquals(List.of(KeyCode.DIGIT_9), in.taps);
    }

    // ---- MageFarmComboModule ----

    private static FarmConfig farm(boolean z, long zMs, long skillMs, boolean require, List<SkillSlot> skills,
                                   List<MobTarget> mobs) {
        return new FarmConfig(true, z, zMs, skillMs, require, null, skills, mobs);
    }

    private static List<String> ids(ActionQueue q) {
        return drain(q).stream().map(Action::id).toList();
    }

    @Test
    void zFiresAtZSpeed() {
        RecordingInput in = new RecordingInput();
        FarmConfig cfg = farm(true, 300, 100000, false, List.of(), List.of());
        MageFarmComboModule m = new MageFarmComboModule(in, () -> cfg, () -> KeyCode.F1, 10);
        ActionQueue q = new ActionQueue(8);
        m.evaluate(snap(1000, 1, null), q);
        assertEquals(List.of("farm-z"), ids(q));
        m.evaluate(snap(1200, 1, null), q);
        assertTrue(q.isEmpty());
        m.evaluate(snap(1300, 1, null), q);
        assertEquals(List.of("farm-z"), ids(q));
        assertEquals("MageFarmComboModule", m.name());
    }

    @Test
    void disabledOrNullConfigDoesNothing() {
        RecordingInput in = new RecordingInput();
        ActionQueue q = new ActionQueue(8);
        new MageFarmComboModule(in, () -> null, () -> KeyCode.F1).evaluate(snap(0, 1, null), q);
        FarmConfig off = new FarmConfig(false, true, 1, 1, false, null, List.of(), List.of());
        new MageFarmComboModule(in, () -> off, () -> KeyCode.F1).evaluate(snap(0, 1, null), q);
        assertTrue(q.isEmpty());
    }

    private static final List<MobTarget> MOBS = List.of(new MobTarget("Apostle", "mob_apostle", true),
            new MobTarget("Deruvish", "mob_deruvish", true), new MobTarget("Off", "mob_off", false));
    private static final List<SkillSlot> ONE_SKILL = List.of(new SkillSlot("Nova", "F2", "DIGIT_3", 5000, true));

    @Test
    void skillsBlockedWhenTargetNotWhitelisted() {
        RecordingInput in = new RecordingInput();
        FarmConfig cfg = farm(false, 300, 100, true, ONE_SKILL, MOBS);
        MageFarmComboModule m = new MageFarmComboModule(in, () -> cfg, () -> KeyCode.F1, 10);
        ActionQueue q = new ActionQueue(8);
        m.evaluate(snap(0, 1, null), q);
        m.evaluate(snap(1000, 1, "mob_other"), q);
        m.evaluate(snap(2000, 1, "mob_off"), q);
        assertTrue(q.isEmpty());
    }

    @Test
    void skillsFireWhenAnyWhitelistedMobMatches() {
        RecordingInput in = new RecordingInput();
        FarmConfig cfg = farm(false, 300, 100, true, ONE_SKILL, MOBS);
        MageFarmComboModule m = new MageFarmComboModule(in, () -> cfg, () -> KeyCode.F1, 10);
        ActionQueue q = new ActionQueue(8);
        m.evaluate(snap(0, 1, "mob_deruvish"), q);
        assertEquals(List.of("farm-skill-Nova"), ids(q));

        MageFarmComboModule m2 = new MageFarmComboModule(in, () -> cfg, () -> KeyCode.F1, 10);
        m2.evaluate(snap(0, 1, "mob_apostle"), q);
        List<Action> fired = drain(q);
        assertEquals(1, fired.size());
        fired.get(0).action().run();
        assertEquals(List.of(KeyCode.F2, KeyCode.DIGIT_3), in.taps);
    }

    @Test
    void noMobGateWhenNoEnabledMobsOrRequireFalse() {
        RecordingInput in = new RecordingInput();
        ActionQueue q = new ActionQueue(8);
        FarmConfig noMobs = farm(false, 300, 100, true, ONE_SKILL, List.of());
        new MageFarmComboModule(in, () -> noMobs, () -> KeyCode.F1).evaluate(snap(0, 1, null), q);
        assertEquals(1, q.size());
        drain(q);
        FarmConfig relaxed = farm(false, 300, 100, false, ONE_SKILL, MOBS);
        new MageFarmComboModule(in, () -> relaxed, () -> KeyCode.F1).evaluate(snap(0, 1, null), q);
        assertEquals(1, q.size());
    }

    @Test
    void skillSkipsBarSwitchWhenAlreadyOnMainBar() {
        RecordingInput in = new RecordingInput();
        FarmConfig cfg = farm(false, 300, 100, false, List.of(new SkillSlot("A", "F1", "DIGIT_1", 0, true)), List.of());
        ActionQueue q = new ActionQueue(8);
        new MageFarmComboModule(in, () -> cfg, () -> KeyCode.F1).evaluate(snap(0, 1, null), q);
        drain(q).forEach(a -> a.action().run());
        assertEquals(List.of(KeyCode.F1, KeyCode.DIGIT_1), in.taps, "the skill bar is always selected first");
    }

    @Test
    void respectsPerSkillCooldownAndGlobalSkillSpeed() {
        RecordingInput in = new RecordingInput();
        List<SkillSlot> skills = List.of(new SkillSlot("Nova", "F1", "DIGIT_3", 5000, true),
                new SkillSlot("Off", "F1", "DIGIT_5", 0, false),
                new SkillSlot("Fast", "F1", "DIGIT_1", 1000, true));
        FarmConfig cfg = farm(false, 300, 500, false, skills, List.of());
        MageFarmComboModule m = new MageFarmComboModule(in, () -> cfg, () -> KeyCode.F1, 10);
        ActionQueue q = new ActionQueue(8);

        m.evaluate(snap(0, 1, null), q);
        assertEquals(List.of("farm-skill-Nova"), ids(q));
        m.evaluate(snap(400, 1, null), q); // global skillSpeed not elapsed
        assertTrue(q.isEmpty());
        m.evaluate(snap(500, 1, null), q); // Nova on cooldown -> Fast
        assertEquals(List.of("farm-skill-Fast"), ids(q));
        m.evaluate(snap(1000, 1, null), q); // both on cooldown
        assertTrue(q.isEmpty());
        m.evaluate(snap(1500, 1, null), q); // Fast ready again
        assertEquals(List.of("farm-skill-Fast"), ids(q));
        m.evaluate(snap(5000, 1, null), q); // Nova ready again (priority order)
        assertEquals(List.of("farm-skill-Nova"), ids(q));
    }
}
