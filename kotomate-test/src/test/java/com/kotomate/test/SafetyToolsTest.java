package com.kotomate.test;

import com.kotomate.app.AppContext;
import com.kotomate.app.BlackBoxTestAccess;
import com.kotomate.app.GameWatch;
import com.kotomate.app.Notifier;
import com.kotomate.app.NotifierTestAccess;
import com.kotomate.core.action.ActionSteps;
import com.kotomate.core.action.ActionQueue;
import com.kotomate.core.config.ProfileConfig;
import com.kotomate.core.config.ProfileConfig.Point2D;
import com.kotomate.core.config.ProfileConfig.Profile;
import com.kotomate.core.config.ProfileConfig.SafetyConfig;
import com.kotomate.input.DryRunInputProvider;
import com.kotomate.input.HotkeyListener;
import com.kotomate.input.InputProvider;
import com.kotomate.input.KeyCode;
import com.kotomate.modules.InventoryGate;
import com.kotomate.vision.CapturedFrame;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.OptionalDouble;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/** Dry run, black box, death / disconnect / frozen-screen watch and phone alerts. */
class SafetyToolsTest {

    @TempDir
    Path dir;
    private String oldProfile;
    private String oldTemplates;

    private static final class Rec implements InputProvider {
        final List<String> events = new ArrayList<>();

        @Override public void pressKey(KeyCode key) { events.add("down:" + key); }
        @Override public void releaseKey(KeyCode key) { events.add("up:" + key); }
        @Override public void releaseAll() { events.add("releaseAll"); }
        @Override public void moveMouse(int x, int y) { events.add("move:" + x + "," + y); }
        @Override public void pressRightMouse() { events.add("right"); }
    }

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

    private static CapturedFrame solid(int w, int h, int grey) {
        byte[] px = new byte[w * h * 3];
        java.util.Arrays.fill(px, (byte) grey);
        return new CapturedFrame(w, h, 0, px);
    }

    private static SafetyConfig safety() {
        return ProfileConfig.defaultSafetyConfig();
    }

    // ---- dry run ------------------------------------------------------------------------------

    @Test
    void dryRunSwallowsInputsAndDescribesThem() {
        Rec real = new Rec();
        List<String> seen = new ArrayList<>();
        DryRunInputProvider in = new DryRunInputProvider(real, seen::add);
        in.tap(KeyCode.F1);
        assertEquals(List.of("down:F1", "up:F1"), real.events);

        real.events.clear();
        in.setDryRun(true);
        in.tap(KeyCode.DIGIT_3);
        in.rightClick(812, 440);
        in.leftClick(5, 6);
        assertTrue(real.events.isEmpty(), "nothing reaches the game");
        assertEquals(List.of("tuş 3", "sağ tık (812, 440)", "sol tık (5, 6)"), seen);
        assertEquals(3, in.suppressedCount());

        in.releaseAll();
        assertEquals(List.of("releaseAll"), real.events, "releasing held keys always goes through");
    }

    @Test
    void appContextFollowsTheDryRunSwitchInTheProfile() {
        Rec real = new Rec();
        AppContext ctx = new AppContext(real, noHotkeys(), new MockCaptureSource(64, 36, new byte[64 * 36 * 3]));
        ctx.inputProvider().tap(KeyCode.F2);
        assertEquals(2, real.events.size());

        ctx.updateProfile(ctx.profile().withSafety(ctx.profile().safety().withDryRun(true)));
        real.events.clear();
        ctx.inputProvider().tap(KeyCode.F2);
        assertTrue(real.events.isEmpty());
        assertEquals(1, ctx.dryRunLines().size());
        assertTrue(ctx.dryRunLines().get(0).endsWith("tuş F2"));
        assertTrue(ctx.preflightWarnings().stream().anyMatch(w -> w.startsWith("Kuru çalıştırma")));
        ctx.shutdown();
    }

    private static HotkeyListener noHotkeys() {
        return new HotkeyListener() {
            @Override public void register(KeyCode key, Runnable callback) { }
            @Override public void close() { }
        };
    }

    // ---- config ------------------------------------------------------------------------------

    @Test
    void safetySettingsSurviveSaveAndLoad() throws Exception {
        Path file = dir.resolve("p.properties");
        SafetyConfig s = safety().withDryRun(true).withBlackBox(false).withDeathByHp(false)
                .withDeathAnchor(new Point2D(10, 20)).withDisconnectAnchor(new Point2D(30, 40))
                .withFreezeCheck(true, 45).withAlerts(true).withTelegram(" 123:abc ", "-99")
                .withDiscordWebhook("https://discord.example/hook");
        ProfileConfig.save(ProfileConfig.defaultProfile().withSafety(s), file);
        Profile loaded = ProfileConfig.load(file);
        assertEquals(s, loaded.safety());
        assertEquals("123:abc", loaded.safety().telegramToken(), "token is trimmed");
        assertTrue(loaded.safety().telegramReady());

        Profile old = ProfileConfig.defaultProfile();
        assertFalse(old.safety().dryRun());
        assertTrue(old.safety().blackBox());
        assertTrue(old.safety().deathByHp());
        assertFalse(old.safety().alerts());
        assertEquals(5, safety().withFreezeCheck(true, 1).freezeSeconds(), "freeze window has a floor");
    }

    // ---- game watch --------------------------------------------------------------------------

    private static GameWatch.Reading reading(long t, Double hp, double death, double dc, byte[] sig) {
        return new GameWatch.Reading(t, hp == null ? OptionalDouble.empty() : OptionalDouble.of(hp), death, dc, sig);
    }

    @Test
    void emptyHpForThreeSecondsMeansDeathReportedOnce() {
        GameWatch w = new GameWatch();
        SafetyConfig cfg = safety();
        assertNull(w.feed(reading(0, 0.0, 0, 0, null), cfg));
        assertNull(w.feed(reading(2_000, 0.0, 0, 0, null), cfg));
        assertEquals(GameWatch.Alarm.DEATH_HP, w.feed(reading(3_000, 0.0, 0, 0, null), cfg));
        assertNull(w.feed(reading(9_000, 0.0, 0, 0, null), cfg), "latched until reset");
        w.reset();
        assertNull(w.feed(reading(10_000, 0.5, 0, 0, null), cfg));
        assertNull(w.feed(reading(11_000, 0.0, 0, 0, null), cfg), "a refill restarts the clock");
        assertNull(w.feed(reading(20_000, 0.0, 0, 0, null), cfg.withDeathByHp(false)));
    }

    @Test
    void windowSamplesNeedThreeFramesAndAnAnchor() {
        GameWatch w = new GameWatch();
        SafetyConfig none = safety();
        for (int i = 0; i < 5; i++) assertNull(w.feed(reading(i, 1.0, 0.95, 0.95, null), none));
        SafetyConfig cfg = safety().withDisconnectAnchor(new Point2D(1, 1)).withDeathAnchor(new Point2D(2, 2));
        GameWatch w2 = new GameWatch();
        assertNull(w2.feed(reading(0, 1.0, 0.95, 0, null), cfg));
        assertNull(w2.feed(reading(1, 1.0, 0.50, 0, null), cfg), "one miss restarts the count");
        assertNull(w2.feed(reading(2, 1.0, 0.95, 0, null), cfg));
        assertNull(w2.feed(reading(3, 1.0, 0.95, 0, null), cfg));
        assertEquals(GameWatch.Alarm.DEATH_SCREEN, w2.feed(reading(4, 1.0, 0.95, 0, null), cfg));
        GameWatch w3 = new GameWatch();
        for (int i = 0; i < 2; i++) assertNull(w3.feed(reading(i, 1.0, 0, 0.9, null), cfg));
        assertEquals(GameWatch.Alarm.DISCONNECT, w3.feed(reading(2, 1.0, 0, 0.9, null), cfg));
    }

    @Test
    void unchangedPictureForTheWindowMeansFrozen() {
        GameWatch w = new GameWatch();
        SafetyConfig cfg = safety().withFreezeCheck(true, 10);
        byte[] a = GameWatch.signature(solid(192, 108, 40));
        byte[] b = GameWatch.signature(solid(192, 108, 90));
        assertNotNull(a);
        assertNull(w.feed(reading(0, 1.0, 0, 0, a), cfg));
        assertNull(w.feed(reading(9_000, 1.0, 0, 0, a), cfg));
        assertNull(w.feed(reading(9_500, 1.0, 0, 0, b), cfg), "a change restarts the window");
        assertNull(w.feed(reading(19_000, 1.0, 0, 0, b), cfg));
        assertEquals(GameWatch.Alarm.FROZEN, w.feed(reading(19_500, 1.0, 0, 0, b), cfg));
        GameWatch off = new GameWatch();
        assertNull(off.feed(reading(0, 1.0, 0, 0, a), cfg.withFreezeCheck(false, 10)));
        assertNull(off.feed(reading(60_000, 1.0, 0, 0, a), cfg.withFreezeCheck(false, 10)));
    }

    @Test
    void aFewChangedCellsCountAsMovement() {
        CapturedFrame f1 = solid(192, 108, 40);
        CapturedFrame f2 = solid(192, 108, 40);
        // paint a small moving thing: 3 grid cells' worth of pixels (cells are 2x2 px here)
        for (int x = 0; x < 6; x++) {
            int o = f2.pixelOffset(x, 1);
            f2.pixels()[o] = f2.pixels()[o + 1] = f2.pixels()[o + 2] = (byte) 200;
        }
        GameWatch w = new GameWatch();
        SafetyConfig cfg = safety().withFreezeCheck(true, 5);
        assertNull(w.feed(reading(0, 1.0, 0, 0, GameWatch.signature(f1)), cfg));
        assertNull(w.feed(reading(4_000, 1.0, 0, 0, GameWatch.signature(f2)), cfg));
        assertNull(w.feed(reading(8_000, 1.0, 0, 0, GameWatch.signature(f1)), cfg));
        assertEquals(4, w.stillSeconds(12_000));
    }

    // ---- black box ---------------------------------------------------------------------------

    @Test
    void blackBoxKeepsRecentHalfSizeFramesAndWritesADump() throws Exception {
        AtomicLong now = new AtomicLong(1_000_000);
        var box = BlackBoxTestAccess.create(dir.resolve("bb"), () -> true, now::get);
        for (int i = 0; i < 30; i++) {
            box.offerFrame(solid(40, 20, i));
            now.addAndGet(100);
        }
        assertEquals(6, box.frameCount(), "one frame per 500 ms");
        for (int i = 0; i < 20; i++) {
            box.offerFrame(solid(40, 20, i));
            now.addAndGet(600);
        }
        assertEquals(10, box.frameCount(), "ring keeps the last 10");
        box.event("test olayı");
        assertTrue(box.dump("Kritik Can!"));
        Path out = box.lastDump();
        assertNotNull(out);
        assertTrue(out.getFileName().toString().endsWith("-kritik-can"));
        try (Stream<Path> files = Files.list(out)) {
            assertEquals(11, files.count(), "10 frames + events.txt");
        }
        var img = javax.imageio.ImageIO.read(out.resolve("frame-01.png").toFile());
        assertEquals(20, img.getWidth());
        String events = Files.readString(out.resolve("events.txt"));
        assertTrue(events.startsWith("Sebep: Kritik Can!"));
        assertTrue(events.contains("test olayı"));

        assertFalse(box.dump("tekrar"), "rate limited");
        now.addAndGet(31_000);
        assertTrue(box.dump("tekrar"));
    }

    @Test
    void blackBoxRespectsTheSwitchAndPrunesOldDumps() throws Exception {
        AtomicLong now = new AtomicLong(0);
        var off = BlackBoxTestAccess.create(dir.resolve("off"), () -> false, now::get);
        off.offerFrame(solid(8, 8, 1));
        assertEquals(0, off.frameCount());
        assertFalse(off.dump("x"));
        assertFalse(Files.exists(dir.resolve("off")));

        Path bb = dir.resolve("bb2");
        var box = BlackBoxTestAccess.create(bb, () -> true, now::get);
        box.offerFrame(solid(8, 8, 1));
        for (int i = 0; i < 25; i++) {
            now.addAndGet(1_000); // distinct second stamps
            assertNotNull(box.dumpNow("elle " + i));
        }
        try (Stream<Path> dumps = Files.list(bb)) {
            assertEquals(20, dumps.count());
        }
        assertEquals("envanter-acilamadi", BlackBoxTestAccess.slug("Envanter açılamadı"));
    }

    // ---- notifier ----------------------------------------------------------------------------

    private record Sent(String url, String type, String body) {
    }

    @Test
    void alertsGoToBothChannelsOncePerKindPerMinute() {
        List<Sent> sent = new ArrayList<>();
        AtomicLong now = new AtomicLong(0);
        SafetyConfig[] cfg = {safety()};
        Notifier n = NotifierTestAccess.create(() -> cfg[0], (u, t, b) -> {
            sent.add(new Sent(u, t, b));
            return new Notifier.Response(200, "{}");
        }, now::get);
        n.alert("DEATH", "öldü");
        assertTrue(sent.isEmpty(), "alerts are off by default");

        cfg[0] = safety().withAlerts(true).withTelegram("123:abc", "-42")
                .withDiscordWebhook("https://discord.example/hook");
        n.alert("DEATH", "Ölüm \"algılandı\"");
        assertEquals(2, sent.size());
        assertEquals("https://api.telegram.org/bot123:abc/sendMessage", sent.get(0).url());
        assertTrue(sent.get(0).body().startsWith("chat_id=-42&text=Kotomate%3A+"));
        assertEquals("https://discord.example/hook", sent.get(1).url());
        assertEquals("{\"content\":\"Kotomate: Ölüm \\\"algılandı\\\"\"}", sent.get(1).body());

        n.alert("DEATH", "again");
        assertEquals(2, sent.size(), "same kind within a minute is dropped");
        n.alert("FROZEN", "donma");
        assertEquals(4, sent.size(), "other kinds still go out");
        now.addAndGet(61_000);
        n.alert("DEATH", "again");
        assertEquals(6, sent.size());
    }

    @Test
    void testButtonReportsPerChannelAndChatIdLookupParsesTheLastChat() {
        SafetyConfig[] cfg = {safety()};
        Notifier n = NotifierTestAccess.create(() -> cfg[0], (u, t, b) -> {
            if (u.contains("getUpdates")) {
                return new Notifier.Response(200, "{\"result\":[{\"message\":{\"chat\":{\"id\":11}}},"
                        + "{\"message\":{\"chat\": {\"id\": -1002}}}]}");
            }
            if (u.contains("discord")) throw new java.io.IOException("offline");
            return new Notifier.Response(401, "");
        }, () -> 0);
        assertEquals(1, n.test().size());
        assertTrue(n.test().get(0).contains("girilmedi"));
        cfg[0] = safety().withTelegram("t", "c").withDiscordWebhook("https://discord.example/x");
        assertEquals(List.of("Telegram: hata (HTTP 401)", "Discord: gönderilemedi (IOException)"), n.test());
        assertEquals("-1002", n.findTelegramChatId("t"));
        assertNull(n.findTelegramChatId(" "));
    }

    // ---- inventory gate ----------------------------------------------------------------------

    @Test
    void inventoryGateReportsAFailedOpen() {
        AtomicInteger failed = new AtomicInteger();
        CapturedFrame f = solid(4, 4, 0);
        InventoryGate gate = new InventoryGate(() -> f, x -> false, () -> true, failed::incrementAndGet);
        Rec in = new Rec();
        ActionSteps steps = new ActionSteps(ms -> { }, new ActionQueue(4), 10);
        assertEquals(InventoryGate.Opened.FAILED, gate.ensureOpen(in, steps));
        assertEquals(1, failed.get());
        InventoryGate open = new InventoryGate(() -> f, x -> true, () -> true, failed::incrementAndGet);
        assertEquals(InventoryGate.Opened.ALREADY, open.ensureOpen(in, steps));
        assertEquals(1, failed.get());
    }
}
