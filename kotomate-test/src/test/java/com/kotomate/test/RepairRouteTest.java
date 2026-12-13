package com.kotomate.test;

import com.kotomate.core.action.Action;
import com.kotomate.core.action.ActionQueue;
import com.kotomate.core.config.ProfileConfig;
import com.kotomate.core.config.ProfileConfig.Point2D;
import com.kotomate.core.config.ProfileConfig.RouteConfig;
import com.kotomate.core.config.ProfileConfig.SupplyConfig;
import com.kotomate.core.fsm.FSMState;
import com.kotomate.core.nav.Coord;
import com.kotomate.core.nav.Route;
import com.kotomate.core.snapshot.Snapshot;
import com.kotomate.input.DryRunInputProvider;
import com.kotomate.input.HumanizedInputProvider;
import com.kotomate.input.InputProvider;
import com.kotomate.input.KeyCode;
import com.kotomate.input.KeyTiming;
import com.kotomate.modules.RepairRouteModule;
import com.kotomate.modules.RepairRouteModule.Step;
import com.kotomate.modules.RepairSwapModule;
import com.kotomate.modules.ScreenProbe;
import com.kotomate.modules.Walker;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.HashMap;
import java.util.function.Supplier;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RepairRouteTest {

    /** Records every input as text. */
    static class Recorder implements InputProvider {
        final List<String> log = new ArrayList<>();

        @Override
        public void pressKey(KeyCode key) {
            log.add("down " + key);
        }

        @Override
        public void releaseKey(KeyCode key) {
            log.add("up " + key);
        }

        @Override
        public void tap(KeyCode key) {
            log.add(key.name());
        }

        @Override
        public void moveMouse(int x, int y) {
            log.add("move " + x + "," + y);
        }

        @Override
        public void pressLeftMouse() {
            log.add("click");
        }
    }

    // ---- input ----

    @Test
    void typeTextTapsEachKeyAndShiftsCapitals() {
        Recorder r = new Recorder();
        r.typeText("tp T1");
        assertEquals(List.of("T", "P", "SPACE", "down SHIFT", "T", "up SHIFT", "DIGIT_1"), r.log);
    }

    @Test
    void sendChatLineWrapsTheTextInEnter() {
        Recorder r = new Recorder();
        r.sendChatLine("tptp");
        assertEquals(List.of("ENTER", "T", "P", "T", "P", "ENTER"), r.log);
    }

    @Test
    void unsupportedCharactersSendNothing() {
        Recorder r = new Recorder();
        assertThrows(IllegalArgumentException.class, () -> r.sendChatLine("tp!"));
        assertThrows(IllegalArgumentException.class, () -> r.typeText("ç"));
        assertEquals(List.of(), r.log);
    }

    @Test
    void dryRunSwallowsTypedText() {
        Recorder real = new Recorder();
        List<String> sink = new ArrayList<>();
        DryRunInputProvider dry = new DryRunInputProvider(real, sink::add);
        dry.setDryRun(true);
        dry.sendChatLine("tptp");
        assertEquals(List.of(), real.log);
        assertEquals(List.of("tuş ENTER", "tuş T", "tuş P", "tuş T", "tuş P", "tuş ENTER"), sink);
    }

    @Test
    void humanizedTypingHoldsEveryKey() {
        Recorder real = new Recorder() {
            @Override
            public void tap(KeyCode key) {
                throw new AssertionError("humanized must press/release, not tap");
            }
        };
        List<Long> sleeps = new ArrayList<>();
        var h = new HumanizedInputProvider(real, KeyTiming.DEFAULT, new Random(1), sleeps::add, true);
        h.typeText("ab");
        assertEquals(List.of("down A", "up A", "down B", "up B"), real.log);
        assertEquals(4, sleeps.size(), "a hold and a gap per key");
    }

    // ---- profile ----

    @Test
    void routeSectionIsOffByDefaultAndRoundTrips(@TempDir Path dir) throws Exception {
        ProfileConfig.Profile d = ProfileConfig.defaultProfile();
        assertFalse(d.route().enabled());
        assertEquals("tptp", d.route().chatLine());
        RouteConfig r = d.route().withEnabled(true).withRouteName("sundries")
                .withCoordRegion(new ProfileConfig.Rect(268, 107, 50, 12))
                .withClicks(new Point2D(900, 400), new Point2D(950, 500),
                        List.of(new Point2D(1000, 600), new Point2D(1050, 600)), null)
                .withChatLine("tptp");
        Path f = dir.resolve("p.properties");
        ProfileConfig.save(d.withRoute(r), f);
        assertEquals(r, ProfileConfig.load(f).route());
        // A wither elsewhere keeps the route section.
        assertEquals(r, d.withRoute(r).withMainSkillBar("F2").route());
    }

    // ---- module ----

    static final Route ROUTE = new Route("sundries", "Karus",
            List.of(new Coord(500, 560), new Coord(497, 565), new Coord(497, 567)));

    /** A player position the fake walker moves one unit per call. */
    static final class FakeWalker implements Walker {
        final AtomicReference<Coord> pos;
        int stops;
        boolean frozen;

        FakeWalker(Coord start) {
            pos = new AtomicReference<>(start);
        }

        @Override
        public void walkTo(Coord current, Coord target) {
            if (frozen) return;
            Coord p = pos.get();
            pos.set(new Coord(p.x() + Integer.signum(target.x() - p.x()), p.y() + Integer.signum(target.y() - p.y())));
        }

        @Override
        public void stop() {
            stops++;
        }
    }

    static RouteConfig ready() {
        return ProfileConfig.defaultRouteConfig().withEnabled(true)
                .withClicks(new Point2D(900, 400), new Point2D(950, 500), List.of(new Point2D(1000, 600)), null);
    }

    static SupplyConfig town() {
        return ProfileConfig.defaultSupplyConfig().withTownKeys("F1", "DIGIT_9");
    }

    static Snapshot snap(long t, Map<String, Double> bars) {
        return new Snapshot(t, 0, 10, 10, FSMState.MONITORING, bars, null, null, 0);
    }

    /** Ticks the module every 100 ms, running queued actions at once, until it stops or {@code max} ticks. */
    static long drive(RepairRouteModule m, ActionQueue q, long t, int max, Map<String, Double> bars) {
        for (int i = 0; i < max; i++, t += 100) {
            m.evaluate(snap(t, bars), q);
            Action a;
            while ((a = q.poll()) != null) a.action().run();
            if (m.step() == Step.DONE || m.step() == Step.ABORT) break;
        }
        return t;
    }

    RepairRouteModule module(Recorder in, RouteConfig cfg, FakeWalker w, List<Route> routes) {
        return new RepairRouteModule(in, () -> cfg, RepairRouteTest::town, ProfileConfig::defaultRepairConfig,
                () -> Optional.ofNullable(w.pos.get()), name -> routes, w, ms -> { });
    }

    @Test
    void doesNothingWhileTheRouteIsOff() {
        Recorder in = new Recorder();
        FakeWalker w = new FakeWalker(new Coord(500, 560));
        RepairRouteModule m = module(in, ProfileConfig.defaultRouteConfig(), w, List.of(ROUTE));
        assertFalse(m.start(0));
        drive(m, new ActionQueue(8), 0, 20, Map.of());
        assertEquals(Step.IDLE, m.step());
        assertEquals(List.of(), in.log);
    }

    @Test
    void fullTripTownWalkRepairChat() {
        Recorder in = new Recorder();
        FakeWalker w = new FakeWalker(new Coord(501, 559)); // spawned next to the route start
        RepairRouteModule m = module(in, ready(), w, List.of(ROUTE));
        assertTrue(m.start(0));
        assertFalse(m.start(0), "already running");
        drive(m, new ActionQueue(8), 0, 400, Map.of());
        assertEquals(Step.DONE, m.step(), m.abortReason());
        assertTrue(w.pos.get().distance(new Coord(497, 567)) <= ready().arriveRadius(), "at the NPC");
        assertTrue(w.stops >= 1);
        assertEquals(List.of("F1", "DIGIT_9",
                "move 900,400", "click", "move 950,500", "click", "move 1000,600", "click", "ESCAPE",
                "ENTER", "T", "P", "T", "P", "ENTER"), in.log);
    }

    @Test
    void abortsWithoutARecordedRoute() {
        Recorder in = new Recorder();
        FakeWalker w = new FakeWalker(new Coord(500, 560));
        RepairRouteModule m = module(in, ready(), w, List.of());
        assertTrue(m.start(0));
        drive(m, new ActionQueue(8), 0, 200, Map.of());
        assertEquals(Step.ABORT, m.step());
        assertTrue(m.abortReason().contains("sundries"), m.abortReason());
    }

    @Test
    void abortsWhenTheWalkGetsStuckAndNeverClicksTheNpc() {
        Recorder in = new Recorder();
        FakeWalker w = new FakeWalker(new Coord(500, 560));
        w.frozen = true;
        RepairRouteModule m = module(in, ready(), w, List.of(ROUTE));
        assertTrue(m.start(0));
        drive(m, new ActionQueue(8), 0, 2000, Map.of());
        assertEquals(Step.ABORT, m.step());
        assertTrue(m.abortReason().startsWith("sıkıştı"), m.abortReason());
        assertEquals(List.of("F1", "DIGIT_9"), in.log, "only the town keys were sent");
    }

    @Test
    void abortsWhenTheNpcIsNotCalibrated() {
        Recorder in = new Recorder();
        FakeWalker w = new FakeWalker(new Coord(500, 560));
        RouteConfig cfg = ready().withClicks(null, null, List.of(new Point2D(1, 1)), null);
        RepairRouteModule m = module(in, cfg, w, List.of(ROUTE));
        assertTrue(m.start(0));
        drive(m, new ActionQueue(8), 0, 400, Map.of());
        assertEquals(Step.ABORT, m.step());
        assertTrue(m.abortReason().contains("NPC"));
    }

    @Test
    void abortsWhenTheWeaponIsStillRedAfterTheRepair() {
        Recorder in = new Recorder();
        FakeWalker w = new FakeWalker(new Coord(500, 560));
        RepairRouteModule m = module(in, ready(), w, List.of(ROUTE));
        assertTrue(m.start(0));
        drive(m, new ActionQueue(8), 0, 400, Map.of(RepairSwapModule.PROBE, 0.95));
        assertEquals(Step.ABORT, m.step());
        assertFalse(in.log.contains("ENTER"), "no chat line after a failed repair");
    }

    @Test
    void stopEndsTheTripAndStopsWalking() {
        FakeWalker w = new FakeWalker(new Coord(500, 560));
        w.frozen = true; // still walking (not yet stuck) when stopped
        RepairRouteModule m = module(new Recorder(), ready(), w, List.of(ROUTE));
        m.start(0);
        drive(m, new ActionQueue(8), 0, 70, Map.of()); // town wait is 6 s, then about 1 s of walking
        assertEquals(Step.WALK_ROUTE, m.step());
        m.stop();
        assertEquals(Step.IDLE, m.step());
        assertTrue(w.stops >= 1);
    }

    // ---- Sundries repair flow ----

    /** Templates that exist, and where each is on screen (absent key: not visible now). */
    static final class FakeProbe implements ScreenProbe {
        final Set<String> templates;
        final Map<String, Point2D> visible = new HashMap<>();

        FakeProbe(String... templates) {
            this.templates = Set.of(templates);
        }

        @Override
        public boolean has(String name) {
            return templates.contains(name);
        }

        @Override
        public Optional<Point2D> find(String name) {
            return has(name) ? Optional.ofNullable(visible.get(name)) : Optional.empty();
        }
    }

    RepairRouteModule module(Recorder in, RouteConfig cfg, FakeWalker w, Supplier<int[]> origin, ScreenProbe probe) {
        return new RepairRouteModule(in, () -> cfg, RepairRouteTest::town, ProfileConfig::defaultRepairConfig,
                () -> Optional.ofNullable(w.pos.get()), name -> List.of(ROUTE), w, ms -> { }, origin, probe);
    }

    static int clickIndex(List<String> log, String move) {
        int i = log.indexOf(move);
        assertTrue(i >= 0 && i + 1 < log.size() && log.get(i + 1).equals("click"), move + " in " + log);
        return i;
    }

    @Test
    void defaultsAreTheSundriesScreenshotPoints() {
        RouteConfig d = ProfileConfig.defaultRouteConfig();
        assertEquals(new Point2D(1255, 322), d.repairMenu());
        assertEquals(List.of(new Point2D(1443, 310)), d.repairItems());
        assertEquals(new Point2D(1565, 137), d.closeButton());
        assertEquals(null, d.npcClick(), "the NPC moves with the standing spot: label or calibration");
    }

    @Test
    void clearedItemListAndDefaultsRoundTrip(@TempDir Path dir) throws Exception {
        ProfileConfig.Profile d = ProfileConfig.defaultProfile();
        Path f = dir.resolve("p.properties");
        ProfileConfig.save(d, f);
        assertEquals(d.route(), ProfileConfig.load(f).route());
        RouteConfig cleared = d.route().withClicks(null, d.route().repairMenu(), List.of(), d.route().closeButton());
        ProfileConfig.save(d.withRoute(cleared), f);
        assertEquals(List.of(), ProfileConfig.load(f).route().repairItems());
    }

    @Test
    void pointsAreRelativeToTheGameWindow() {
        Recorder in = new Recorder();
        FakeWalker w = new FakeWalker(new Coord(501, 559));
        RepairRouteModule m = module(in, ready().withClicks(new Point2D(900, 400), new Point2D(950, 500),
                List.of(new Point2D(1000, 600)), new Point2D(1100, 100)), w, () -> new int[]{-8, 40}, ScreenProbe.NONE);
        assertTrue(m.start(0));
        drive(m, new ActionQueue(8), 0, 400, Map.of());
        assertEquals(Step.DONE, m.step(), m.abortReason());
        int npc = clickIndex(in.log, "move 892,440");
        int menu = clickIndex(in.log, "move 942,540");
        int item = clickIndex(in.log, "move 992,640");
        int close = clickIndex(in.log, "move 1092,140");
        assertTrue(npc < menu && menu < item && item < close);
        assertFalse(in.log.contains("ESCAPE"), "closed with the X");
    }

    @Test
    void npcLabelOnScreenIsClickedBelowAndTemplatesDriveTheDialog() {
        Recorder in = new Recorder();
        FakeWalker w = new FakeWalker(new Coord(501, 559));
        FakeProbe probe = new FakeProbe(ScreenProbe.NPC_LABEL, ScreenProbe.REPAIR_OPTION, ScreenProbe.REPAIR_WINDOW);
        probe.visible.put(ScreenProbe.NPC_LABEL, new Point2D(978, 391));
        probe.visible.put(ScreenProbe.REPAIR_OPTION, new Point2D(1257, 323));
        probe.visible.put(ScreenProbe.REPAIR_WINDOW, new Point2D(1300, 140));
        RouteConfig cfg = ready().withClicks(null, new Point2D(1, 1), List.of(new Point2D(1443, 310)), null);
        RepairRouteModule m = module(in, cfg, w, () -> new int[]{0, 0}, probe);
        assertTrue(m.start(0));
        drive(m, new ActionQueue(8), 0, 400, Map.of());
        assertEquals(Step.DONE, m.step(), m.abortReason());
        int npc = clickIndex(in.log, "move 978,441");
        int option = clickIndex(in.log, "move 1257,323");
        int item = clickIndex(in.log, "move 1443,310");
        assertTrue(npc < option && option < item);
        assertFalse(in.log.contains("move 1,1"), "the template wins over the calibrated option");
    }

    @Test
    void abortsWhenTheDialogNeverOpensAndRepairsNothing() {
        Recorder in = new Recorder();
        FakeWalker w = new FakeWalker(new Coord(501, 559));
        FakeProbe probe = new FakeProbe(ScreenProbe.REPAIR_OPTION); // template exists, never visible
        RepairRouteModule m = module(in, ready(), w, () -> new int[]{0, 0}, probe);
        assertTrue(m.start(0));
        drive(m, new ActionQueue(8), 0, 600, Map.of());
        assertEquals(Step.ABORT, m.step());
        assertTrue(m.abortReason().contains("diyalo"), m.abortReason());
        assertFalse(in.log.contains("move 1000,600"), "no item clicked");
        assertFalse(in.log.contains("ENTER"), "no chat line");
    }

    @Test
    void abortsWhenTheRepairWindowNeverOpens() {
        Recorder in = new Recorder();
        FakeWalker w = new FakeWalker(new Coord(501, 559));
        FakeProbe probe = new FakeProbe(ScreenProbe.REPAIR_WINDOW);
        RepairRouteModule m = module(in, ready(), w, () -> new int[]{0, 0}, probe);
        assertTrue(m.start(0));
        drive(m, new ActionQueue(8), 0, 600, Map.of());
        assertEquals(Step.ABORT, m.step());
        assertTrue(m.abortReason().contains("tamir penceresi"), m.abortReason());
        assertFalse(in.log.contains("move 1000,600"));
    }

    @Test
    void abortsWhenTheGameWindowIsGone() {
        Recorder in = new Recorder();
        FakeWalker w = new FakeWalker(new Coord(501, 559));
        RepairRouteModule m = module(in, ready(), w, () -> null, ScreenProbe.NONE);
        assertTrue(m.start(0));
        drive(m, new ActionQueue(8), 0, 400, Map.of());
        assertEquals(Step.ABORT, m.step());
        assertTrue(m.abortReason().contains("pencere"), m.abortReason());
        assertFalse(in.log.contains("click"), "nothing clicked");
    }

    @Test
    void emptyItemListFallsBackToTheRepairWeaponSlot() {
        Recorder in = new Recorder();
        FakeWalker w = new FakeWalker(new Coord(501, 559));
        RouteConfig cfg = ready().withClicks(new Point2D(900, 400), new Point2D(950, 500), List.of(), null);
        var repair = ProfileConfig.defaultRepairConfig().withWeaponSlot(new Point2D(1442, 309));
        RepairRouteModule m = new RepairRouteModule(in, () -> cfg, RepairRouteTest::town, () -> repair,
                () -> Optional.ofNullable(w.pos.get()), name -> List.of(ROUTE), w, ms -> { },
                () -> new int[]{100, 100}, ScreenProbe.NONE);
        assertTrue(m.start(0));
        drive(m, new ActionQueue(8), 0, 400, Map.of());
        assertEquals(Step.DONE, m.step(), m.abortReason());
        clickIndex(in.log, "move 1442,309"); // a screen point already, not shifted
    }

    @Test
    void dryRunTripSendsNoRealInput() {
        Recorder real = new Recorder();
        List<String> sink = new ArrayList<>();
        DryRunInputProvider dry = new DryRunInputProvider(real, sink::add);
        dry.setDryRun(true);
        FakeWalker w = new FakeWalker(new Coord(501, 559));
        RouteConfig cfg = ready();
        RepairRouteModule m = new RepairRouteModule(dry, () -> cfg, RepairRouteTest::town,
                ProfileConfig::defaultRepairConfig, () -> Optional.ofNullable(w.pos.get()), name -> List.of(ROUTE),
                w, ms -> { }, () -> new int[]{0, 0}, ScreenProbe.NONE);
        assertTrue(m.start(0));
        drive(m, new ActionQueue(8), 0, 400, Map.of());
        assertEquals(Step.DONE, m.step(), m.abortReason());
        assertEquals(List.of(), real.log);
        assertFalse(sink.isEmpty());
    }

    @Test
    void weaponNeedsRepairReadsTheExistingProbe() {
        var cfg = ProfileConfig.defaultRepairConfig();
        assertTrue(RepairRouteModule.weaponNeedsRepair(snap(0, Map.of(RepairSwapModule.PROBE, 0.9)), cfg));
        assertFalse(RepairRouteModule.weaponNeedsRepair(snap(0, Map.of(RepairSwapModule.PROBE, 0.1)), cfg));
        assertFalse(RepairRouteModule.weaponNeedsRepair(snap(0, Map.of()), cfg));
    }
}
