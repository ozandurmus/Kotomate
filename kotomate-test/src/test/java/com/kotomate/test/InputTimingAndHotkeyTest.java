package com.kotomate.test;

import com.kotomate.core.action.Action;
import com.kotomate.app.ActionWorker;
import com.kotomate.app.AppContext;
import com.kotomate.core.action.ActionQueue;
import com.kotomate.core.event.Event;
import com.kotomate.core.fsm.FSM;
import com.kotomate.core.fsm.FSMState;
import com.kotomate.input.HotkeyListener;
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
import java.util.concurrent.atomic.AtomicInteger;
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

    @Test
    void actionWorkerDoesNotExecuteWhilePausedOrIdle() throws Exception {
        FSM fsm = new FSM();
        ActionQueue q = new ActionQueue(10);
        AtomicInteger runs = new AtomicInteger();
        ActionWorker worker = new ActionWorker(fsm, q);
        worker.start();
        try {
            // IDLE (initial state): action must not run
            assertEquals(FSMState.IDLE, fsm.current());
            q.offer(new Action("idle", 1, runs::incrementAndGet));
            awaitDrained(q);
            assertEquals(0, runs.get());
            assertEquals(FSMState.IDLE, fsm.current());

            // PAUSED: action must not run
            fsm.transition(new Event.RunRequested());
            fsm.transition(new Event.PauseRequested());
            assertEquals(FSMState.PAUSED, fsm.current());
            q.offer(new Action("paused", 1, runs::incrementAndGet));
            awaitDrained(q);
            assertEquals(0, runs.get());
            assertEquals(FSMState.PAUSED, fsm.current());

            // Positive control: MONITORING executes
            CountDownLatch ran = new CountDownLatch(1);
            fsm.transition(new Event.ResumeRequested());
            q.offer(new Action("monitoring", 1, () -> {
                runs.incrementAndGet();
                ran.countDown();
            }));
            assertTrue(ran.await(2, TimeUnit.SECONDS));
            assertEquals(1, runs.get());
        } finally {
            worker.stop();
        }
    }

    /** Waits until the worker has polled every queued action, then lets it finish the gating check. */
    private static void awaitDrained(ActionQueue q) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
        while (!q.isEmpty() && System.nanoTime() < deadline) Thread.sleep(10);
        assertTrue(q.isEmpty(), "worker did not poll the queued action");
        Thread.sleep(100);
    }

    @Test
    void emergencyStopPausesClearsQueueAndReleasesAll() {
        Recorder rec = new Recorder();
        HotkeyListener noop = new HotkeyListener() {
            @Override public void register(KeyCode key, Runnable callback) { }
            @Override public void close() { }
        };
        AppContext ctx = new AppContext(rec, noop, new MockCaptureSource(8, 8, new byte[8 * 8 * 3]));
        ctx.fsm().transition(new Event.RunRequested());
        assertEquals(FSMState.MONITORING, ctx.fsm().current());
        ctx.actionQueue().offer(new Action("a", 1, () -> { }));
        ctx.actionQueue().offer(new Action("b", 2, () -> { }));
        assertFalse(ctx.actionQueue().isEmpty());

        ctx.emergencyStop();

        assertEquals(FSMState.PAUSED, ctx.fsm().current());
        assertTrue(ctx.actionQueue().isEmpty());
        assertEquals(List.of("releaseAll"), rec.events);
    }
}
