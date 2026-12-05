package com.kotomate.test;

import com.kotomate.app.MainWorker;
import com.kotomate.core.action.ActionQueue;
import com.kotomate.core.event.Event;
import com.kotomate.core.fsm.FSM;
import com.kotomate.core.snapshot.Snapshot;
import com.kotomate.core.snapshot.SnapshotPublisher;
import com.kotomate.modules.AutomationModule;
import com.kotomate.vision.VisionEngine;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class MainWorkerTest {

    private static final class CountingModule implements AutomationModule {
        final AtomicInteger calls = new AtomicInteger();

        @Override public String name() { return "counting"; }
        @Override public void evaluate(Snapshot snapshot, ActionQueue queue) { calls.incrementAndGet(); }
    }

    private static void awaitFrames(SnapshotPublisher publisher, int minFrameIndex) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 5000;
        while (System.currentTimeMillis() < deadline) {
            Snapshot s = publisher.latest();
            if (s != null && s.frameIndex() >= minFrameIndex) return;
            Thread.sleep(5);
        }
        fail("worker did not reach frame " + minFrameIndex);
    }

    @Test
    void disabledModuleIsSkippedAndReEnabledModuleIsEvaluated() throws Exception {
        MockCaptureSource capture = new MockCaptureSource(8, 8, new byte[8 * 8 * 3]);
        FSM fsm = new FSM();
        fsm.transition(new Event.RunRequested());
        SnapshotPublisher publisher = new SnapshotPublisher();
        CountingModule module = new CountingModule();
        AtomicBoolean enabled = new AtomicBoolean(false);

        MainWorker worker = MainWorker.builder(capture, new VisionEngine(), fsm, new ActionQueue(16), publisher)
                .modules(List.of(module))
                .pollIntervalMs(1)
                .moduleEnabled(m -> enabled.get())
                .build();
        worker.start();
        try {
            awaitFrames(publisher, 5);
            assertEquals(0, module.calls.get(), "disabled module must not be evaluated");

            enabled.set(true);
            int base = publisher.latest().frameIndex();
            awaitFrames(publisher, base + 3);
            assertTrue(module.calls.get() > 0, "re-enabled module must be evaluated");
        } finally {
            worker.stop();
        }
    }

    @Test
    void liveProbesAreClampedIntoTheSnapshot() throws Exception {
        FSM fsm = new FSM();
        fsm.transition(new Event.RunRequested());
        SnapshotPublisher publisher = new SnapshotPublisher();
        MainWorker worker = MainWorker.builder(new MockCaptureSource(8, 8, new byte[8 * 8 * 3]), new VisionEngine(),
                        fsm, new ActionQueue(16), publisher)
                .liveBars(List::of)
                .liveProbes(frame -> Map.of("repair.red", 0.75, "vip.empty", 1.4))
                .pollIntervalMs(1)
                .build();
        worker.start();
        try {
            awaitFrames(publisher, 2);
            Snapshot s = publisher.latest();
            assertEquals(0.75, s.bar("repair.red").orElseThrow(), 1e-9);
            assertEquals(1.0, s.bar("vip.empty").orElseThrow(), 1e-9);
        } finally {
            worker.stop();
        }
    }
}
