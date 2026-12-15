package com.kotomate.test;

import com.kotomate.core.logging.StepTimer;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StepTimerTest {

    @Test
    void reportsAverageAndWorstOncePerPeriodSlowestFirst() {
        StepTimer t = new StepTimer(1000);
        assertNull(t.reportIfDue(0), "first call only starts the period");
        t.add("analiz", 2_000_000);
        t.add("analiz", 4_000_000);
        t.add("mod.Loot", 330_000_000);
        t.round();
        t.round();
        assertNull(t.reportIfDue(500));
        String line = t.reportIfDue(1000);
        assertNotNull(line);
        assertTrue(line.contains("2 tur"), line);
        assertTrue(line.contains("analiz 3.0/4.0 x2"), line);
        assertTrue(line.indexOf("mod.Loot") < line.indexOf("analiz"), "slowest first: " + line);
        assertNull(t.reportIfDue(1500), "a new period started");
        assertTrue(t.reportIfDue(2000).contains("0 tur"));
    }

    @Test
    void timeRecordsTheBodyAndReturnsItsResult() {
        StepTimer t = new StepTimer(10);
        t.reportIfDue(0);
        int v = t.time("x", () -> 7);
        t.time("y", () -> { });
        assertTrue(v == 7);
        String line = t.reportIfDue(10);
        assertTrue(line.contains(" x ") && line.contains(" y "), line);
    }
}
