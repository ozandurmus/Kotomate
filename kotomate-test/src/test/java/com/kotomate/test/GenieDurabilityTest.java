package com.kotomate.test;

import com.kotomate.core.action.Action;
import com.kotomate.core.action.ActionQueue;
import com.kotomate.core.config.ProfileConfig;
import com.kotomate.core.config.ProfileConfig.Point2D;
import com.kotomate.core.config.ProfileConfig.RepairConfig;
import com.kotomate.core.config.ProfileConfig.RepairExtras;
import com.kotomate.core.fsm.FSMState;
import com.kotomate.core.snapshot.Snapshot;
import com.kotomate.input.InputProvider;
import com.kotomate.input.KeyCode;
import com.kotomate.modules.DurabilityText;
import com.kotomate.modules.DurabilityText.Durability;
import com.kotomate.modules.InventoryGate;
import com.kotomate.modules.RepairSwapModule;
import com.kotomate.vision.CapturedFrame;
import com.kotomate.vision.LogTextImage;
import com.kotomate.vision.TesseractCliChatReader;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** Two additions to Rpr: switching the Genie hammer on when no healthy weapon is left, and durability tracking. */
class GenieDurabilityTest {
    private static final Point2D WEAPON = new Point2D(10, 10);
    private static final Point2D BACKUP_A = new Point2D(30, 10);
    private static final Point2D BACKUP_B = new Point2D(50, 10);
    private static final Point2D GENIE_BUTTON = new Point2D(10, 50);
    private static final Point2D GENIE_OTHER = new Point2D(30, 50);
    private static final Point2D GENIE_CHECKBOX = new Point2D(50, 50);
    private static final Point2D GENIE_CLOSE = new Point2D(70, 50);

    private static final class Rec implements InputProvider {
        final List<String> events = new ArrayList<>();
        int mx;
        int my;

        @Override public void pressKey(KeyCode key) { events.add("key:" + key); }
        @Override public void releaseKey(KeyCode key) { }
        @Override public void moveMouse(int x, int y) { mx = x; my = y; }
        @Override public void pressLeftMouse() { events.add("left:" + mx + "," + my); }
        @Override public void pressRightMouse() { events.add("right:" + mx + "," + my); }
    }

    /** 80x60 gray frame with red squares (weapon broken) and blue squares (a ticked box) on the given points. */
    private static CapturedFrame frame(List<Point2D> red, List<Point2D> blue) {
        int w = 80;
        int h = 60;
        byte[] px = new byte[w * h * 3];
        for (int i = 0; i < px.length; i++) px[i] = (byte) 90;
        paint(px, w, h, red, 220, 20, 20);
        paint(px, w, h, blue, 60, 170, 230);
        return new CapturedFrame(w, h, 1L, px);
    }

    private static void paint(byte[] px, int w, int h, List<Point2D> pts, int r, int g, int b) {
        for (Point2D p : pts) {
            for (int y = Math.max(0, p.y() - 4); y < Math.min(h, p.y() + 4); y++) {
                for (int x = Math.max(0, p.x() - 4); x < Math.min(w, p.x() + 4); x++) {
                    int o = (y * w + x) * 3;
                    px[o] = (byte) r;
                    px[o + 1] = (byte) g;
                    px[o + 2] = (byte) b;
                }
            }
        }
    }

    private static Snapshot snap(long ts, double red) {
        Map<String, Double> bars = new HashMap<>();
        bars.put("hp", 1.0);
        bars.put(RepairSwapModule.PROBE, red);
        return new Snapshot(ts, 0, 10, 10, FSMState.MONITORING, bars, null, null, 0);
    }

    private static void runAll(ActionQueue q) {
        Action a;
        while ((a = q.poll()) != null) a.action().run();
    }

    // ---- durability text ----------------------------------------------------------------------

    @Test
    void durabilityLineIsReadFromOcrTextAndMisreadsAreDropped() {
        assertEquals(new Durability(1645, 11000), DurabilityText.parse("Durability : 1645 / 11000 (14%) _ il"));
        assertEquals(new Durability(1645, 11000), DurabilityText.parse(List.of("Rare item", "Long Spear",
                "Durability - 1645 / 11000 (14%)", "Attack Power : 122")));
        assertEquals(new Durability(1642, 11000), DurabilityText.parse("Durability| 1642 / 11000 [14%) ci"));
        assertEquals(new Durability(1645, 11000), DurabilityText.parse("Durability : 1645 i 11000 (14%) CT na"));
        assertEquals(new Durability(400, 11000), DurabilityText.parse("Durabilty : 400/11,000"));
        // The percentage disagrees with the numbers: a misread digit, not trusted.
        assertNull(DurabilityText.parse("Durability : 9645 / 11000 (14%)"));
        // Current above the maximum: wrong.
        assertNull(DurabilityText.parse("Durability : 12000 / 11000"));
        assertNull(DurabilityText.parse("Attack Power : 122"));
        assertNull(DurabilityText.parse((String) null));
    }

    @Test
    void theRealTooltipIsReadByTesseract() throws Exception {
        TesseractCliChatReader ocr = new TesseractCliChatReader();
        Assumptions.assumeTrue(ocr.isAvailable(), "tesseract not installed");
        CapturedFrame tip = load("/fixtures/tooltip-durability.png");
        Durability d = DurabilityText.parse(ocr.readLinesScaled(LogTextImage.forOcr(tip, 80)));
        assertEquals(new Durability(1645, 11000), d);
    }

    private static CapturedFrame load(String name) throws Exception {
        try (InputStream in = GenieDurabilityTest.class.getResourceAsStream(name)) {
            assertNotNull(in, name);
            BufferedImage img = ImageIO.read(in);
            byte[] px = new byte[img.getWidth() * img.getHeight() * 3];
            int i = 0;
            for (int y = 0; y < img.getHeight(); y++) {
                for (int x = 0; x < img.getWidth(); x++) {
                    int rgb = img.getRGB(x, y);
                    px[i++] = (byte) (rgb >> 16);
                    px[i++] = (byte) (rgb >> 8);
                    px[i++] = (byte) rgb;
                }
            }
            return new CapturedFrame(img.getWidth(), img.getHeight(), 1, px);
        }
    }

    // ---- Genie hammer -------------------------------------------------------------------------

    private static RepairConfig genie(boolean on) {
        RepairExtras x = RepairExtras.DEFAULT.withGenieOnNoWeapon(on).withGeniePoint("button", GENIE_BUTTON)
                .withGeniePoint("other", GENIE_OTHER).withGeniePoint("checkbox", GENIE_CHECKBOX)
                .withGeniePoint("close", GENIE_CLOSE);
        return ProfileConfig.defaultRepairConfig().withEnabled(true).withWeaponSlot(WEAPON).withProbeSize(8)
                .withHammerSlot("F2", "DIGIT_7").withCooldownMs(1000).withSwapEnabled(true).withUseHammer(false)
                .withSwapItems(List.of(BACKUP_A)).withToggleInventory(false).withExtras(x);
    }

    private static List<String> runGenie(RepairConfig cfg, CapturedFrame shown) {
        Rec rec = new Rec();
        RepairSwapModule m = new RepairSwapModule(rec, () -> cfg, () -> KeyCode.F1, ms -> { },
                new InventoryGate(() -> shown, f -> true, () -> true));
        ActionQueue q = new ActionQueue(10);
        m.evaluate(snap(0, 1.0), q);
        runAll(q);
        return rec.events;
    }

    @Test
    void noHealthyWeaponLeftOpensTheGenieTicksTheHammerAndClosesIt() {
        // Weapon and its only backup broken, hammer box not ticked yet.
        List<String> ev = runGenie(genie(true), frame(List.of(WEAPON, BACKUP_A), List.of()));
        assertEquals(List.of("left:10,50", "left:30,50", "left:50,50", "left:70,50"), ev,
                "↓, Other, tick the box, X");
    }

    @Test
    void anAlreadyTickedBoxIsNotClickedAgain() {
        List<String> ev = runGenie(genie(true), frame(List.of(WEAPON, BACKUP_A), List.of(GENIE_CHECKBOX)));
        assertEquals(List.of("left:10,50", "left:30,50", "left:70,50"), ev, "a click would untick it");
    }

    @Test
    void theGenieIsLeftAloneWhileABackupIsHealthyOrTheOptionIsOff() {
        assertEquals(List.of("right:30,10"), runGenie(genie(true), frame(List.of(WEAPON), List.of())));
        assertEquals(List.of(), runGenie(genie(false), frame(List.of(WEAPON, BACKUP_A), List.of())));
    }

    @Test
    void nothingIsClickedInsideAGenieWindowThatDidNotOpen() {
        Rec rec = new Rec();
        RepairConfig cfg = genie(true);
        CapturedFrame shown = frame(List.of(WEAPON, BACKUP_A), List.of());
        RepairSwapModule m = new RepairSwapModule(rec, () -> cfg, () -> KeyCode.F1, ms -> { },
                new InventoryGate(() -> shown, f -> true, () -> true));
        // The learned close button: an orange box; the frame shows gray there (the window is not open).
        byte[] px = new byte[16 * 16 * 3];
        for (int i = 0; i < px.length; i += 3) {
            px[i] = (byte) 230;
            px[i + 1] = (byte) 120;
            px[i + 2] = (byte) 20;
        }
        CapturedFrame closeButton = new CapturedFrame(16, 16, 1L, px);
        m.setGenieWindowSample(() -> closeButton);
        ActionQueue q = new ActionQueue(10);
        m.evaluate(snap(0, 1.0), q);
        runAll(q);
        assertEquals(List.of("left:10,50"), rec.events, "only the ↓ button");
    }

    // ---- durability tracking ------------------------------------------------------------------

    /** Tooltip OCR stand-in: the durability of whatever the mouse rests on. */
    private static RepairSwapModule durability(Rec rec, RepairConfig cfg, Map<String, Integer> dur) {
        CapturedFrame f = frame(List.of(), List.of());
        RepairSwapModule m = new RepairSwapModule(rec, () -> cfg, () -> KeyCode.F1, ms -> { },
                new InventoryGate(() -> f, x -> true, () -> true));
        m.setTooltipOcr(img -> {
            Integer d = dur.get(rec.mx + "," + rec.my);
            return d == null ? List.of() : List.of("Durability : " + d + " / 11000");
        });
        return m;
    }

    private static RepairConfig durabilityCfg() {
        return genie(false).withSwapItems(List.of(BACKUP_A, BACKUP_B)).withExtras(RepairExtras.DEFAULT
                .withDurabilityMode(true).withDurabilityMin(400));
    }

    @Test
    void belowTheMinimumTheFirstBackupAtOrAboveItIsWorn() {
        Rec rec = new Rec();
        Map<String, Integer> dur = new HashMap<>(Map.of("10,10", 350, "30,10", 390, "50,10", 2000));
        RepairSwapModule m = durability(rec, durabilityCfg(), dur);
        ActionQueue q = new ActionQueue(10);
        m.evaluate(snap(0, 0.0), q);
        runAll(q);
        assertEquals(List.of("right:50,10"), rec.events, "A is below 400 too: B");
        assertEquals(10, rec.mx, "the mouse rests on the worn weapon again");
        assertEquals(10, rec.my);
        assertNotNull(m.lastDurability());
    }

    @Test
    void aboveTheMinimumOrWithNoGoodBackupNothingIsClicked() {
        Rec rec = new Rec();
        Map<String, Integer> dur = new HashMap<>(Map.of("10,10", 1645, "30,10", 100, "50,10", 300));
        RepairSwapModule m = durability(rec, durabilityCfg(), dur);
        ActionQueue q = new ActionQueue(10);
        m.evaluate(snap(0, 0.0), q);
        runAll(q);
        assertEquals(List.of(), rec.events);
        assertEquals(new Durability(1645, 11000), m.lastDurability());
        // Below 400, every backup below 400 as well: the Genie repairs, nothing is worn.
        dur.put("10,10", 350);
        m.evaluate(snap(10_000, 0.0), q);
        runAll(q);
        assertEquals(List.of(), rec.events);
        assertEquals(10, rec.mx);
    }

    @Test
    void aTooltipOverTheInventoryAnchorDoesNotMakeItToggleTheInventory() {
        // Live bug: the weapon's tooltip covers the anchor, the inventory looked closed and the bag was clicked
        // (closing it), over and over. The anchor reads "closed" whenever the mouse rests on a slot.
        Rec rec = new Rec();
        Point2D bag = new Point2D(70, 55);
        RepairConfig cfg = durabilityCfg().withToggleInventory(true).withInventoryButton(bag);
        Map<String, Integer> dur = new HashMap<>(Map.of("10,10", 350, "30,10", 2000));
        CapturedFrame f = frame(List.of(), List.of());
        RepairSwapModule m = new RepairSwapModule(rec, () -> cfg, () -> KeyCode.F1, ms -> { },
                new InventoryGate(() -> f, x -> rec.my > 20, () -> true, null, () -> bag));
        m.setMouseReturn(() -> new Point2D(rec.mx, rec.my), () -> new Point2D(40, 40));
        m.setTooltipOcr(img -> {
            Integer d = dur.get(rec.mx + "," + rec.my);
            return d == null ? List.of() : List.of("Durability : " + d + " / 11000");
        });
        ActionQueue q = new ActionQueue(10);
        for (long t = 0; t < 30_000; t += 3_000) {
            m.evaluate(snap(t, 0.0), q);
            runAll(q);
        }
        assertFalse(rec.events.stream().anyMatch(e -> e.startsWith("left")), "the bag is never clicked");
        assertEquals("right:30,10", rec.events.get(0), "the backup is still worn");
    }

    @Test
    void withEveryWeaponWornOutRprTurnsItselfOff() {
        Rec rec = new Rec();
        Map<String, Integer> dur = new HashMap<>(Map.of("10,10", 350, "30,10", 100, "50,10", 300));
        RepairSwapModule m = durability(rec, durabilityCfg(), dur);
        java.util.concurrent.atomic.AtomicInteger off = new java.util.concurrent.atomic.AtomicInteger();
        m.setOnOutOfWeapons(off::incrementAndGet);
        ActionQueue q = new ActionQueue(10);
        m.evaluate(snap(0, 0.0), q);
        runAll(q);
        assertEquals(1, off.get(), "worn and both backups below 400: Rpr lets go");
        assertEquals(List.of(), rec.events, "nothing clicked");
    }

    @Test
    void anUnreadableBackupKeepsRprOn() {
        Rec rec = new Rec();
        Map<String, Integer> dur = new HashMap<>(Map.of("10,10", 350, "30,10", 100)); // B's tooltip not read
        RepairSwapModule m = durability(rec, durabilityCfg(), dur);
        java.util.concurrent.atomic.AtomicInteger off = new java.util.concurrent.atomic.AtomicInteger();
        m.setOnOutOfWeapons(off::incrementAndGet);
        ActionQueue q = new ActionQueue(10);
        m.evaluate(snap(0, 0.0), q);
        runAll(q);
        assertEquals(0, off.get(), "B is not known to be worn out");
    }

    @Test
    void withEveryWeaponRedRprOpensTheGenieThenTurnsItselfOff() {
        Rec rec = new Rec();
        RepairConfig cfg = genie(true);
        CapturedFrame shown = frame(List.of(WEAPON, BACKUP_A), List.of());
        RepairSwapModule m = new RepairSwapModule(rec, () -> cfg, () -> KeyCode.F1, ms -> { },
                new InventoryGate(() -> shown, f -> true, () -> true));
        java.util.concurrent.atomic.AtomicInteger off = new java.util.concurrent.atomic.AtomicInteger();
        m.setOnOutOfWeapons(off::incrementAndGet);
        ActionQueue q = new ActionQueue(10);
        m.evaluate(snap(0, 1.0), q);
        runAll(q);
        assertEquals(List.of("left:10,50", "left:30,50", "left:50,50", "left:70,50"), rec.events, "Genie first");
        assertEquals(1, off.get());
        // With a healthy backup Rpr stays on.
        Rec rec2 = new Rec();
        RepairSwapModule m2 = new RepairSwapModule(rec2, () -> cfg, () -> KeyCode.F1, ms -> { },
                new InventoryGate(() -> frame(List.of(WEAPON), List.of()), f -> true, () -> true));
        m2.setOnOutOfWeapons(off::incrementAndGet);
        m2.evaluate(snap(0, 1.0), q);
        runAll(q);
        assertEquals(1, off.get());
    }

    @Test
    void durabilityTrackingNeedsOneTwoHandedWeapon() {
        RepairConfig c = durabilityCfg();
        assertTrue(c.durabilityReady());
        assertFalse(c.withDual(c.dual().withOn(true)).durabilityReady());
        assertFalse(c.withWeaponSlot(null).durabilityReady());
    }

    @Test
    void genieAndDurabilitySettingsSurviveSaveAndLoad(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("profile.properties");
        RepairConfig c = genie(true).withExtras(genie(true).extras().withDurabilityMode(true)
                .withDurabilityMin(650));
        ProfileConfig.save(ProfileConfig.defaultProfile().withRepair(c), file);
        assertEquals(c, ProfileConfig.load(file).repair());
        assertEquals(c.extras(), c.withCooldownMs(9).withDual(c.dual().withOn(true)).extras(), "withers keep it");
        ProfileConfig.save(ProfileConfig.defaultProfile(), file);
        assertEquals(RepairExtras.DEFAULT, ProfileConfig.load(file).repair().extras());
    }
}
