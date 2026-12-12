package com.kotomate.app;

import com.kotomate.input.HotkeyListener;
import com.kotomate.input.InputProvider;
import com.kotomate.input.KeyCode;
import com.kotomate.modules.RepairRouteModule;
import com.kotomate.test.MockCaptureSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The main window's "Tamir rotası" button: wiring in AppContext and the status line. */
class RepairRouteUiTest {
    @TempDir
    Path dir;
    private String oldProfile;

    @BeforeEach
    void isolate() {
        oldProfile = System.getProperty("kotomate.profile.path");
        System.setProperty("kotomate.profile.path", dir.resolve("profile.properties").toString());
    }

    @AfterEach
    void restore() {
        if (oldProfile == null) System.clearProperty("kotomate.profile.path");
        else System.setProperty("kotomate.profile.path", oldProfile);
    }

    private static AppContext context() {
        InputProvider none = new InputProvider() {
            @Override
            public void pressKey(KeyCode key) {
            }

            @Override
            public void releaseKey(KeyCode key) {
            }
        };
        HotkeyListener noHotkeys = new HotkeyListener() {
            @Override
            public void register(KeyCode key, Runnable callback) {
            }

            @Override
            public void close() {
            }
        };
        return new AppContext(none, noHotkeys, new MockCaptureSource(64, 36, new byte[64 * 36 * 3]));
    }

    @Test
    void theTripIsAModuleOfTheSessionAndNeedsARunningBot() {
        AppContext ctx = context();
        RepairRouteModule m = ctx.repairRoute();
        assertNotNull(m);
        assertTrue(ctx.modules().contains(m));
        assertFalse(ctx.repairRouteActive());
        String why = ctx.startRepairRoute();
        assertTrue(why != null && why.contains("BAŞLAT"), why);
        assertEquals(RepairRouteModule.Step.IDLE, m.step());
        ctx.stopRepairRoute(); // harmless when idle
        assertFalse(ctx.repairRouteActive());
    }

    @Test
    void routeActionsAreRecognisedForStop() {
        assertTrue(AppContext.isRouteAction("repair-route"));
        assertTrue(AppContext.isRouteAction("walk-click"));
        assertFalse(AppContext.isRouteAction("potion-hp"));
    }

    @Test
    void statusLineNamesTheStepAndTheAbortReason() {
        AppContext ctx = context();
        RepairRouteModule m = ctx.repairRoute();
        assertEquals("Tamir rotası: bekliyor (kuru)", MainWindow.routeStatus(m, true));
        assertEquals("Tamir rotası: bekliyor", MainWindow.routeStatus(m, false));
    }
}
