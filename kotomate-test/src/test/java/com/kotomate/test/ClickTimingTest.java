package com.kotomate.test;

import com.kotomate.core.config.InputConfig;
import com.kotomate.input.HumanizedInputProvider;
import com.kotomate.input.InputProvider;
import com.kotomate.input.KeyCode;
import com.kotomate.input.KeyTiming;
import com.kotomate.input.MouseTiming;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

/** Knight Online ignores quick clicks: every click rests on the target and holds the button, both settable. */
class ClickTimingTest {
    private static final class Rec implements InputProvider {
        final List<String> log = new ArrayList<>();

        @Override public void pressKey(KeyCode key) { log.add("down " + key); }
        @Override public void releaseKey(KeyCode key) { log.add("up " + key); }
        @Override public void moveMouse(int x, int y) { log.add("move"); }
        @Override public void pressLeftMouse() { log.add("ldown"); }
        @Override public void releaseLeftMouse() { log.add("lup"); }
        @Override public void pressRightMouse() { log.add("rdown"); }
        @Override public void releaseRightMouse() { log.add("rup"); }
    }

    private static HumanizedInputProvider humanized(Rec rec, List<Long> sleeps) {
        return new HumanizedInputProvider(rec, KeyTiming.DEFAULT, new Random(1), ms -> {
            rec.log.add("sleep " + ms);
            sleeps.add(ms);
        }, true);
    }

    @Test
    void clicksRestOnTheTargetThenHoldTheSetTime() {
        Rec rec = new Rec();
        List<Long> sleeps = new ArrayList<>();
        HumanizedInputProvider h = humanized(rec, sleeps);
        h.setMouseTiming(new MouseTiming(250, 120));
        h.rightClick(10, 20);
        assertEquals(List.of("move", "sleep 250", "rdown", "sleep 120", "rup"), rec.log);
        rec.log.clear();
        h.leftClick(10, 20);
        assertEquals(List.of("move", "sleep 250", "ldown", "sleep 120", "lup"), rec.log);
        // A changed setting is used by the next click.
        rec.log.clear();
        h.setMouseTiming(new MouseTiming(0, 300));
        h.rightClick(1, 1);
        assertEquals(List.of("move", "rdown", "sleep 300", "rup"), rec.log);
    }

    @Test
    void keysKeepTheirOwnShortHold() {
        Rec rec = new Rec();
        List<Long> sleeps = new ArrayList<>();
        HumanizedInputProvider h = humanized(rec, sleeps);
        h.setMouseTiming(new MouseTiming(250, 500));
        h.tap(KeyCode.R);
        assertTrue(sleeps.get(0) >= 40 && sleeps.get(0) <= 90, sleeps.toString());
    }

    @Test
    void thePanelIsNarrowedByDraggingItsInnerEdge() {
        double w = com.kotomate.app.MainWindow.PANEL_WIDTH;
        // Docked right: the left edge is dragged; to the right narrows, to the left widens.
        assertEquals(w - 80, com.kotomate.app.MainWindow.draggedWidth(w, 1000, 1080, false));
        assertEquals(w + 40, com.kotomate.app.MainWindow.draggedWidth(w, 1000, 960, false));
        // Docked left: the right edge.
        assertEquals(w - 80, com.kotomate.app.MainWindow.draggedWidth(w, 1000, 920, true));
        // Kept between the limits.
        assertEquals(260, com.kotomate.app.MainWindow.draggedWidth(w, 1000, 1900, false));
        assertEquals(560, com.kotomate.app.MainWindow.draggedWidth(w, 1000, 0, false));
    }

    @Test
    void everyFeatureHidesWithTheTabItsSettingsAreOn() {
        // Farm, Pot, TP, Tamir, Kasa, Loot; Güvenlik (6) and Araçlar (7) hold no feature switch.
        for (com.kotomate.app.AppContext.Feature f : com.kotomate.app.AppContext.Feature.values()) {
            int t = com.kotomate.app.MainWindow.tabOf(f);
            assertTrue(t >= 0 && t <= 5, f + " -> " + t);
        }
        assertEquals(1, com.kotomate.app.MainWindow.tabOf(com.kotomate.app.AppContext.Feature.MINOR));
        assertEquals(3, com.kotomate.app.MainWindow.tabOf(com.kotomate.app.AppContext.Feature.SILAH));
    }

    @Test
    void settingsAreKeptInRangeAndSurviveSaveAndLoad(@TempDir Path dir) throws Exception {
        assertEquals(new InputConfig(250, 120), InputConfig.defaults());
        assertEquals(new InputConfig(0, 10), new InputConfig(-5, 0));
        assertEquals(new InputConfig(2_000, 1_000), new InputConfig(99_999, 99_999));

        Path file = dir.resolve("input.properties");
        assertEquals(InputConfig.defaults(), InputConfig.load(file), "missing file");
        InputConfig c = new InputConfig(300, 150);
        c.save(file);
        assertEquals(c, InputConfig.load(file));
        Files.writeString(file, "click.settleMs=abc\nclick.holdMs=200\n");
        assertEquals(new InputConfig(250, 200), InputConfig.load(file), "a bad value takes its default");
    }
}
