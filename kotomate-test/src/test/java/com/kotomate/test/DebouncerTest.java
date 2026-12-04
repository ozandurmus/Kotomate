package com.kotomate.test;

import com.kotomate.vision.Debouncer;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class DebouncerTest {
    @Test
    void firstTriggerAlwaysFires() {
        assertTrue(new Debouncer(500).trigger("k", 0L));
        assertTrue(new Debouncer(500).trigger("k", 100L));
        assertTrue(new Debouncer(500).trigger("k", 1_700_000_000_000L));
    }

    @Test
    void withinWindowSuppressedAfterWindowFires() {
        Debouncer d = new Debouncer(500);
        assertTrue(d.trigger("k", 0L));
        assertFalse(d.trigger("k", 100L));
        assertFalse(d.trigger("k", 499L));
        assertTrue(d.trigger("k", 500L));
        assertFalse(d.trigger("k", 600L));
    }

    @Test
    void keysAreIndependent() {
        Debouncer d = new Debouncer(500);
        assertTrue(d.trigger("a", 1000L));
        assertTrue(d.trigger("b", 1001L));
        assertFalse(d.trigger("a", 1002L));
        assertFalse(d.trigger("b", 1003L));
    }

    @Test
    void resetClearsState() {
        Debouncer d = new Debouncer(500);
        d.trigger("a", 1000L);
        d.reset();
        assertTrue(d.trigger("a", 1001L));
    }
}
