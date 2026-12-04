package com.kotomate.test;

import com.kotomate.core.action.Action;
import com.kotomate.core.action.ActionQueue;
import com.kotomate.input.HumanizedInputProvider;
import com.kotomate.input.InputProvider;
import com.kotomate.input.KeyCode;
import com.kotomate.input.KeyTiming;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.random.RandomGenerator;

import static org.junit.jupiter.api.Assertions.*;

class InputTimingAndHotkeyTest {

    private static final class Recorder implements InputProvider {
        final List<String> events = new ArrayList<>();

        @Override public void pressKey(KeyCode key) { events.add("press:" + key); }
        @Override public void releaseKey(KeyCode key) { events.add("release:" + key); }
        @Override public void releaseAll() { events.add("releaseAll"); }
    }

    /** Deterministic RNG: nextLong(origin, bound) returns origin + offset, clamped into range. */
    private static RandomGenerator fixedRng(long offset) {
        return new RandomGenerator() {
            @Override public long nextLong() { return offset; }
            @Override public long nextLong(long origin, long bound) { return Math.min(origin + offset, bound - 1); }
        };
    }

    @Test
    void keyTimingValidates() {
        assertThrows(IllegalArgumentException.class, () -> new KeyTiming(null, Duration.ofMillis(10)));
        assertThrows(IllegalArgumentException.class, () -> new KeyTiming(Duration.ofMillis(10), null));
        assertThrows(IllegalArgumentException.class, () -> new KeyTiming(Duration.ZERO, Duration.ofMillis(10)));
        assertThrows(IllegalArgumentException.class,
                () -> new KeyTiming(Duration.ofMillis(50), Duration.ofMillis(40)));
        assertEquals(Duration.ofMillis(40), KeyTiming.DEFAULT.holdMin());
        assertEquals(Duration.ofMillis(90), KeyTiming.DEFAULT.holdMax());
    }

    @Test
    void keyTimingSamplesWithinBounds() {
        RandomGenerator rng = RandomGenerator.getDefault();
        for (int i = 0; i < 1000; i++) {
            long ms = KeyTiming.DEFAULT.sampleHoldMs(rng);
            assertTrue(ms >= 40 && ms <= 90, "out of range: " + ms);
        }
        KeyTiming fixed = new KeyTiming(Duration.ofMillis(55), Duration.ofMillis(55));
        assertEquals(55, fixed.sampleHoldMs(rng));
    }

    @Test
    void tapPressesSleepsThenReleases() {
        Recorder rec = new Recorder();
        List<Long> sleeps = new ArrayList<>();
        HumanizedInputProvider p = new HumanizedInputProvider(rec, KeyTiming.DEFAULT, fixedRng(10), ms -> {
            rec.events.add("sleep");
            sleeps.add(ms);
        });
        p.tap(KeyCode.Q);
        assertEquals(List.of("press:Q", "sleep", "release:Q"), rec.events);
        assertEquals(List.of(50L), sleeps);
    }

    @Test
    void tapReleasesAndRestoresInterruptOnInterruptedException() {
        Recorder rec = new Recorder();
        HumanizedInputProvider p = new HumanizedInputProvider(rec, KeyTiming.DEFAULT, fixedRng(0), ms -> {
            throw new InterruptedException("test");
        });
        try {
            p.tap(KeyCode.ENTER);
            assertTrue(Thread.currentThread().isInterrupted());
            assertEquals(List.of("press:ENTER", "release:ENTER"), rec.events);
        } finally {
            Thread.interrupted(); // clear flag
        }
    }

    @Test
    void pressReleaseAndReleaseAllDelegate() {
        Recorder rec = new Recorder();
        HumanizedInputProvider p = new HumanizedInputProvider(rec);
        p.pressKey(KeyCode.A);
        p.releaseKey(KeyCode.A);
        p.releaseAll();
        assertEquals(List.of("press:A", "release:A", "releaseAll"), rec.events);
    }

    @Test
    void actionQueueClearEmptiesAndWakesWaiters() throws Exception {
        ActionQueue q = new ActionQueue(10);
        q.offer(new Action("a", 1, () -> { }));
        q.offer(new Action("b", 2, () -> { }));
        q.clear();
        assertTrue(q.isEmpty());
        assertEquals(0, q.size());

        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<Action> polled = new AtomicReference<>(new Action("x", 0, () -> { }));
        Thread t = Thread.ofVirtual().start(() -> {
            try {
                started.countDown();
                polled.set(q.poll(5000));
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            } finally {
                done.countDown();
            }
        });
        assertTrue(started.await(2, TimeUnit.SECONDS));
        Thread.sleep(50);
        q.clear();
        // waiter keeps waiting (queue still empty) until timeout or offer; offer wakes it
        q.offer(new Action("c", 1, () -> { }));
        assertTrue(done.await(2, TimeUnit.SECONDS));
        assertEquals("c", polled.get().id());
        t.join(1000);
    }
}
