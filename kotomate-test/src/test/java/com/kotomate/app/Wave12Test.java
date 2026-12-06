package com.kotomate.app;

import com.kotomate.core.action.Action;
import com.kotomate.core.action.ActionQueue;
import com.kotomate.core.config.ProfileConfig;
import com.kotomate.core.config.ProfileConfig.PotConfig;
import com.kotomate.core.config.ProfileConfig.Point2D;
import com.kotomate.core.config.ProfileConfig.Profile;
import com.kotomate.core.config.ProfileConfig.SafetyConfig;
import com.kotomate.core.config.ProfileConfig.SessionConfig;
import com.kotomate.core.config.ProfileConfig.SupplyConfig;
import com.kotomate.core.config.ProfileConfig.WeaponSwapConfig;
import com.kotomate.core.event.Event;
import com.kotomate.core.fsm.FSM;
import com.kotomate.core.snapshot.Snapshot;
import com.kotomate.input.HotkeyListener;
import com.kotomate.input.InputProvider;
import com.kotomate.input.KeyCode;
import com.kotomate.modules.InventoryGate;
import com.kotomate.modules.WeaponSwapModule;
import com.kotomate.test.MockCaptureSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;

/** Wave 12: session stats / limits, remote commands, alert photos, named profiles, supply watch, weapon swap. */
class Wave12Test {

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

    private static class Rec implements InputProvider {
        final List<String> events = new CopyOnWriteArrayList<>();

        @Override public void pressKey(KeyCode key) { events.add("down:" + key); }
        @Override public void releaseKey(KeyCode key) { events.add("up:" + key); }
        @Override public void releaseAll() { }
        @Override public void moveMouse(int x, int y) { events.add("move:" + x + "," + y); }
        @Override public void pressRightMouse() { events.add("right"); }
    }

    private static HotkeyListener noHotkeys() {
        return new HotkeyListener() {
            @Override public void register(KeyCode key, Runnable callback) { }
            @Override public void close() { }
        };
    }

    private AppContext context() {
        return new AppContext(new Rec(), noHotkeys(), new MockCaptureSource(64, 36, new byte[64 * 36 * 3]));
    }

    private static SafetyConfig telegram() {
        return ProfileConfig.defaultSafetyConfig().withAlerts(true).withTelegram("TOKEN", "42");
    }

    // ---- Session stats and limits -----------------------------------------------------------------

    @Test
    void statsCountActionsByCategoryAndSummarise() {
        AtomicLong now = new AtomicLong(0);
        SessionStats s = new SessionStats(now::get);
        s.start();
        for (String id : List.of("potion-hp-DIGIT_1", "potion-hp-DIGIT_1", "potion-mp-DIGIT_2", "potion-minor-DIGIT_8",
                "farm-skill-nova", "magefarm-DIGIT_3", "farm-z", "tp-ali", "tp-pull-0-ali", "repair-cycle",
                "vip-dump", "weapon-swap", "town", "strange")) {
            s.action(id);
        }
        s.count("Alarm");
        now.set(75 * 60_000L);
        assertEquals(2, s.get("HP pot"));
        assertEquals(2, s.get("Skill"));
        assertEquals(2, s.get("TP"));
        assertEquals(1, s.get("Minör"));
        assertEquals(1, s.get("Diğer"));
        String sum = s.summary();
        assertTrue(sum.startsWith("1 sa 15 dk"), sum);
        assertTrue(sum.contains("HP pot 2 (2/sa)"), sum);
        assertTrue(sum.contains("Alarm 1"), sum);
        assertEquals(75, s.minutes());
        s.stop();
        assertFalse(s.running());
    }

    @Test
    void stopTimeIsTheNextOccurrenceAfterTheStart() {
        ZoneId z = ZoneId.of("Europe/Istanbul");
        long start = LocalDate.of(2026, 12, 6).atTime(23, 0).atZone(z).toInstant().toEpochMilli();
        long at = SessionStats.stopAtMs(2 * 60, start, z);
        assertEquals(LocalDate.of(2026, 12, 7).atTime(2, 0).atZone(z).toInstant().toEpochMilli(), at);
        long morning = LocalDate.of(2026, 12, 6).atTime(10, 0).atZone(z).toInstant().toEpochMilli();
        assertEquals(LocalDate.of(2026, 12, 6).atTime(12, 30).atZone(z).toInstant().toEpochMilli(),
                SessionStats.stopAtMs(12 * 60 + 30, morning, z));
        assertEquals(-1, SessionStats.stopAtMs(-1, morning, z));
        assertEquals(-1, new SessionConfig(0, "25:00", 0, true, false, 0, 0).stopAtMinutes());
        assertEquals(90, new SessionConfig(0, "1:30", 0, true, false, 0, 0).stopAtMinutes());
    }

    @Test
    void stopTimePausesOnceWhenReached() {
        AppContext ctx = context();
        try {
            ctx.updateProfile(ctx.profile().withSession(ctx.profile().session().withLimits(0, "03:00")));
            ctx.start();
            long now = System.currentTimeMillis();
            ctx.sessionCheck(now);
            assertNull(ctx.pauseReason());
            ctx.sessionCheck(now + 25 * 3_600_000L); // a day later the stop time has passed for sure
            assertTrue(ctx.pauseReason().startsWith("Durma saati geldi"), ctx.pauseReason());
            ctx.resume();
            ctx.sessionCheck(now + 26 * 3_600_000L);
            assertNull(ctx.pauseReason(), "ends a session only once");
        } finally {
            ctx.shutdown();
        }
    }

    @Test
    void noTargetWatchFiresOnceAfterTheLimitAndResetsOnAMatch() {
        NoTargetWatch w = new NoTargetWatch();
        assertFalse(w.feed(0, true, false, 10));
        assertFalse(w.feed(9_000, true, false, 10));
        assertTrue(w.feed(10_000, true, false, 10));
        assertFalse(w.feed(20_000, true, false, 10)); // latched
        assertFalse(w.feed(21_000, true, true, 10));  // a mob again
        assertFalse(w.feed(30_000, true, false, 10));
        assertTrue(w.feed(31_000, true, false, 10));
        // switched off (paused, farm off) forgets the clock
        assertFalse(w.feed(40_000, false, false, 10));
        assertFalse(w.feed(45_000, true, false, 10));
        assertFalse(w.feed(54_000, true, false, 10));
        assertFalse(w.feed(100_000, true, false, 0));
    }

    // ---- Telegram remote commands -----------------------------------------------------------------

    @Test
    void commandParsingStripsBotNameAndArguments() {
        assertEquals("durum", TelegramRemote.command("/durum"));
        assertEquals("duraklat", TelegramRemote.command("  /Duraklat@KotoBot şimdi"));
        assertNull(TelegramRemote.command("durum"));
        assertNull(TelegramRemote.command("/"));
        assertNull(TelegramRemote.command(null));
    }

    @Test
    void getUpdatesAnswerIsParsed() {
        String json = "{\"ok\":true,\"result\":[{\"update_id\":10,\"message\":{\"message_id\":1,\"from\":{\"id\":42},"
                + "\"chat\":{\"id\":42,\"type\":\"private\"},\"text\":\"/durum\"}},"
                + "{\"update_id\":11,\"message\":{\"chat\":{\"id\":-7},\"text\":\"a\\\"b\\u00e7\"}}]}";
        List<TelegramRemote.Update> u = TelegramRemote.parse(json);
        assertEquals(2, u.size());
        assertEquals(new TelegramRemote.Update(10, "42", "/durum"), u.get(0));
        assertEquals("-7", u.get(1).chatId());
        assertEquals("a\"bç", u.get(1).text());
    }

    @Test
    void remoteSkipsTheBacklogAndAnswersOnlyTheConfiguredChat() {
        List<String> posted = new ArrayList<>();
        List<String> answers = new ArrayList<>();
        answers.add("{\"result\":[{\"update_id\":5,\"message\":{\"chat\":{\"id\":42},\"text\":\"/devam\"}}]}");
        answers.add("{\"result\":[{\"update_id\":6,\"message\":{\"chat\":{\"id\":99},\"text\":\"/duraklat\"}},"
                + "{\"update_id\":7,\"message\":{\"chat\":{\"id\":42},\"text\":\"/durum\"}}]}");
        Notifier.Transport t = (url, ct, body) -> {
            posted.add(url.substring(url.lastIndexOf('/') + 1) + " " + body);
            if (url.endsWith("/getUpdates")) {
                return new Notifier.Response(200, answers.isEmpty() ? "{\"result\":[]}" : answers.removeFirst());
            }
            return new Notifier.Response(200, "{}");
        };
        Notifier n = NotifierTestAccess.create(Wave12Test::telegram, t, System::currentTimeMillis);
        List<String> handled = new ArrayList<>();
        TelegramRemote r = new TelegramRemote(Wave12Test::telegram, () -> true, n, cmd -> {
            handled.add(cmd);
            return new TelegramRemote.Reply("ok " + cmd, null);
        });
        assertEquals(0, r.pollOnce()); // backlog (/devam written before start) is acknowledged, not run
        assertTrue(posted.getFirst().contains("\"offset\":-1"));
        assertEquals(1, r.pollOnce());
        assertEquals(List.of("durum"), handled);
        assertTrue(posted.get(1).contains("\"offset\":6"), posted.toString());
        assertTrue(posted.stream().anyMatch(p -> p.startsWith("sendMessage") && p.contains("ok+durum")));

        TelegramRemote off = new TelegramRemote(Wave12Test::telegram, () -> false, n, cmd -> null);
        int before = posted.size();
        assertEquals(0, off.pollOnce());
        assertEquals(before, posted.size());
    }

    @Test
    void remoteCommandsDriveTheApp() {
        AppContext ctx = context();
        try {
            assertTrue(ctx.onRemoteCommand("yardim").text().contains("/durum"));
            assertTrue(ctx.onRemoteCommand("devam").text().contains("çalışmıyor"));
            assertTrue(ctx.onRemoteCommand("durum").text().startsWith("Durdu"));
            ctx.start();
            ctx.onRemoteCommand("duraklat");
            assertNotNull(ctx.pauseReason());
            assertTrue(ctx.statusLine().startsWith("Duraklatıldı"), ctx.statusLine());
            ctx.onRemoteCommand("devam");
            assertNull(ctx.pauseReason());
        } finally {
            ctx.shutdown();
        }
    }

    // ---- Alert photos -----------------------------------------------------------------------------

    @Test
    void alertWithPhotoUploadsMultipartAndFallsBackToText() {
        List<String> calls = new ArrayList<>();
        List<byte[]> bodies = new ArrayList<>();
        boolean[] fail = {false};
        Notifier.Transport t = new Notifier.Transport() {
            @Override
            public Notifier.Response post(String url, String ct, String body) {
                calls.add(url.substring(url.lastIndexOf('/') + 1));
                return new Notifier.Response(200, "{}");
            }

            @Override
            public Notifier.Response postBytes(String url, String ct, byte[] body) {
                calls.add(url.substring(url.lastIndexOf('/') + 1) + " " + ct.startsWith("multipart/form-data"));
                bodies.add(body);
                return new Notifier.Response(fail[0] ? 500 : 200, "{}");
            }
        };
        AtomicLong now = new AtomicLong(0);
        Notifier n = NotifierTestAccess.create(Wave12Test::telegram, t, now::get);
        n.alert("DEATH", "öldü", () -> new byte[]{1, 2, 3});
        assertEquals(List.of("sendPhoto true"), calls);
        String body = new String(bodies.getFirst(), StandardCharsets.UTF_8);
        assertTrue(body.contains("name=\"chat_id\"") && body.contains("42"));
        assertTrue(body.contains("name=\"photo\"; filename=\"ekran.jpg\""));
        assertTrue(body.contains("Kotomate: öldü"));

        fail[0] = true;
        calls.clear();
        now.addAndGet(Notifier.SAME_KIND_GAP_MS);
        n.alert("DEATH", "yine", () -> new byte[]{1});
        assertEquals(List.of("sendPhoto true", "sendMessage"), calls);

        calls.clear();
        n.alert("OTHER", "foto yok", () -> null);
        assertEquals(List.of("sendMessage"), calls);
    }

    // ---- Named profiles and persistence -----------------------------------------------------------

    @Test
    void namedProfilesSaveLoadAndDelete() throws Exception {
        AppContext ctx = context();
        try {
            ctx.updateProfile(ctx.profile().withMainSkillBar("F2"));
            ctx.saveNamedProfile("Moradon farm");
            ctx.updateProfile(ctx.profile().withMainSkillBar("F3"));
            ctx.saveNamedProfile("ikinci");
            assertEquals(List.of("Moradon farm", "ikinci"), ctx.profileNames());
            ctx.loadNamedProfile("Moradon farm");
            assertEquals("F2", ctx.profile().mainSkillBar());
            assertEquals("F2", ProfileConfig.load().mainSkillBar(), "loaded profile becomes the active file");
            ctx.deleteNamedProfile("ikinci");
            assertEquals(List.of("Moradon farm"), ctx.profileNames());
            assertThrows(IllegalArgumentException.class, () -> ctx.saveNamedProfile("../kaçış"));
            assertThrows(IllegalArgumentException.class, () -> ctx.saveNamedProfile(""));
            assertThrows(java.io.IOException.class, () -> ctx.loadNamedProfile("yok"));
        } finally {
            ctx.shutdown();
        }
    }

    @Test
    void newSectionsRoundTripAndSaveKeepsABackup() throws Exception {
        Path f = dir.resolve("p.properties");
        Profile p = ProfileConfig.defaultProfile()
                .withSession(new SessionConfig(90, "02:30", 30, false, true, 45, 12))
                .withSupply(ProfileConfig.defaultSupplyConfig().withAutoTown(true, 0.25)
                        .withPotOut(true, ProfileConfig.PotOutAction.STOP_ATTACK)
                        .withTownKeys("F4", "DIGIT_9").withTownClick(new Point2D(10, 20)))
                .withWeaponSwap(new WeaponSwapConfig(true, "hp", 0.2, 0.8, new Point2D(1, 2), new Point2D(3, 4), true));
        ProfileConfig.save(p, f);
        Profile back = ProfileConfig.load(f);
        assertEquals(p.session(), back.session());
        assertEquals(p.supply(), back.supply());
        assertEquals(p.weaponSwap(), back.weaponSwap());
        assertFalse(Files.exists(dir.resolve("p.properties.bak")));
        ProfileConfig.save(back.withMainSkillBar("F5"), f);
        assertTrue(Files.exists(dir.resolve("p.properties.bak")));
        assertEquals("F1", ProfileConfig.load(dir.resolve("p.properties.bak")).mainSkillBar());
        assertEquals("F5", ProfileConfig.load(f).mainSkillBar());
    }

    // ---- Supply watch -----------------------------------------------------------------------------

    @Test
    void supplyWatchReportsPotsOutAndLowHpTown() {
        PotConfig hp = new PotConfig(true, "F1", "DIGIT_1", 0.5, 1_000, true);
        PotConfig mp = new PotConfig(false, "F1", "DIGIT_2", 0.5, 1_000, true);
        SupplyConfig cfg = ProfileConfig.defaultSupplyConfig();
        SupplyWatch w = new SupplyWatch();
        assertNull(w.feed(0, OptionalDouble.of(0.40), OptionalDouble.empty(), hp, mp, cfg));
        assertNull(w.feed(5_000, OptionalDouble.of(0.45), OptionalDouble.empty(), hp, mp, cfg)); // pot worked
        assertNull(w.feed(12_000, OptionalDouble.of(0.44), OptionalDouble.empty(), hp, mp, cfg));
        assertEquals(SupplyWatch.Event.HP_POT_OUT,
                w.feed(13_000, OptionalDouble.of(0.43), OptionalDouble.empty(), hp, mp, cfg));
        assertNull(w.feed(30_000, OptionalDouble.of(0.40), OptionalDouble.empty(), hp, mp, cfg)); // latched

        SupplyWatch t = new SupplyWatch();
        SupplyConfig town = cfg.withAutoTown(true, 0.30);
        assertNull(t.feed(0, OptionalDouble.of(0.25), OptionalDouble.empty(), hp, mp, town));
        assertEquals(SupplyWatch.Event.LOW_HP_TOWN,
                t.feed(100, OptionalDouble.of(0.20), OptionalDouble.empty(), hp, mp, town));
        assertNull(t.feed(200, OptionalDouble.of(0.20), OptionalDouble.empty(), hp, mp, town));
        t.reset();
        assertNull(t.feed(300, OptionalDouble.of(0.20), OptionalDouble.empty(), hp, mp, town));
    }

    @Test
    void autoTownStaysLatchedAfterResumeUntilHpRecovers() {
        PotConfig hp = new PotConfig(false, "F1", "DIGIT_1", 0.5, 1_000, true);
        SupplyConfig town = ProfileConfig.defaultSupplyConfig().withAutoTown(true, 0.30);
        SupplyWatch w = new SupplyWatch();
        w.feed(0, OptionalDouble.of(0.2), OptionalDouble.empty(), hp, hp, town);
        assertEquals(SupplyWatch.Event.LOW_HP_TOWN, w.feed(1, OptionalDouble.of(0.2), OptionalDouble.empty(), hp, hp, town));
        w.resetPots(); // resume in town with HP still low
        assertNull(w.feed(2, OptionalDouble.of(0.2), OptionalDouble.empty(), hp, hp, town));
        assertNull(w.feed(3, OptionalDouble.of(0.2), OptionalDouble.empty(), hp, hp, town));
        assertNull(w.feed(4, OptionalDouble.of(0.9), OptionalDouble.empty(), hp, hp, town)); // healed: re-armed
        assertNull(w.feed(5, OptionalDouble.of(0.2), OptionalDouble.empty(), hp, hp, town));
        assertEquals(SupplyWatch.Event.LOW_HP_TOWN, w.feed(6, OptionalDouble.of(0.2), OptionalDouble.empty(), hp, hp, town));
    }

    @Test
    void weaponDragAlwaysReleasesTheMouseButton() {
        Rec in = new Rec() {
            @Override public void releaseLeftMouse() { events.add("release"); }
            @Override public void pressLeftMouse() { events.add("press"); }
        };
        WeaponSwapConfig cfg = new WeaponSwapConfig(true, "mp", 0.30, 0.90, new Point2D(10, 10), new Point2D(500, 400),
                true);
        ActionQueue q = new ActionQueue(10);
        WeaponSwapModule m = new WeaponSwapModule(in, () -> cfg, null, null, ms -> {
            if (ms == 80) Thread.currentThread().interrupt(); // F12 / crit lands mid-drag
        }, InventoryGate.UNKNOWN);
        m.evaluate(mpAt(0, 0.1), q);
        Action swap = q.poll();
        q.offer(new Action("potion-hp-DIGIT_1", 99, () -> in.events.add("POTION"))); // would cut in at a safe point
        try {
            assertThrows(com.kotomate.core.action.ActionSteps.ActionAborted.class, () -> swap.action().run());
        } finally {
            Thread.interrupted();
        }
        int press = in.events.indexOf("press");
        int release = in.events.indexOf("release");
        assertTrue(press >= 0 && release > press, in.events.toString());
        assertTrue(in.events.subList(press, release).stream().noneMatch("POTION"::equals));
    }

    // ---- Weapon swap and the action hook ----------------------------------------------------------

    private static Snapshot mpAt(long t, double mp) {
        return new Snapshot(t, 0, 10, 10, com.kotomate.core.fsm.FSMState.MONITORING, Map.of("hp", 1.0, "mp", mp),
                null, null, 0);
    }

    @Test
    void weaponSwapFollowsTheHysteresis() {
        Rec in = new Rec();
        WeaponSwapConfig cfg = new WeaponSwapConfig(true, "mp", 0.30, 0.90, null, new Point2D(500, 400), false);
        WeaponSwapModule m = new WeaponSwapModule(in, () -> cfg, null, null, ms -> { }, InventoryGate.UNKNOWN);
        ActionQueue q = new ActionQueue(10);
        m.evaluate(mpAt(0, 0.50), q);
        assertEquals(0, q.size());
        m.evaluate(mpAt(1_000, 0.20), q);
        Action a = q.poll();
        assertEquals("weapon-swap", a.id());
        a.action().run();
        assertTrue(in.events.contains("move:500,400"), in.events.toString());
        assertEquals(WeaponSwapModule.Worn.RECOVERY, m.worn());
        m.evaluate(mpAt(10_000, 0.60), q); // between low and high: keep the recovery weapon
        assertEquals(0, q.size());
        m.evaluate(mpAt(20_000, 0.95), q);
        q.poll().action().run();
        assertEquals(WeaponSwapModule.Worn.MAIN, m.worn());
        assertEquals(2, m.swapCount());
    }

    @Test
    void actionWorkerReportsEveryExecutedAction() throws Exception {
        FSM fsm = new FSM();
        fsm.transition(new Event.RunRequested());
        ActionQueue q = new ActionQueue(10);
        ActionWorker worker = new ActionWorker(fsm, q);
        List<String> done = new CopyOnWriteArrayList<>();
        worker.setOnActionDone(done::add);
        worker.start();
        try {
            q.offer(new Action("potion-hp-DIGIT_1", 20, () -> { }));
            q.offer(new Action("farm-z", 5, () -> { }));
            long until = System.currentTimeMillis() + 3_000;
            while (done.size() < 2 && System.currentTimeMillis() < until) Thread.sleep(10);
            assertEquals(List.of("potion-hp-DIGIT_1", "farm-z"), done);
        } finally {
            worker.stop();
        }
    }
}
