package com.kotomate.app;

import com.kotomate.core.action.Action;
import com.kotomate.core.action.ActionQueue;
import com.kotomate.core.event.Event;
import com.kotomate.core.fsm.FSM;
import com.kotomate.core.fsm.FSMState;
import com.kotomate.core.logging.Log;
import com.kotomate.core.snapshot.Snapshot;
import com.kotomate.input.DryRunInputProvider;
import com.kotomate.input.InputProvider;
import com.kotomate.input.KeyCode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.*;

/** Session log file: inputs, actions, what was seen and Kotomate log lines; old files pruned. */
class SessionLogTest {

    @TempDir
    Path dir;

    private static String read(Path f) throws Exception {
        return Files.readString(f, StandardCharsets.UTF_8);
    }

    @Test
    void writesTaggedLinesAndCollectsKotomateLogs() throws Exception {
        SessionLog log = new SessionLog(dir, System::currentTimeMillis);
        log.line("GİRDİ", "ignored before open");
        log.open();
        assertTrue(log.isOpen());
        log.line("GİRDİ", "tuş 1");
        Log.info("AppContext", "Duraklatıldı: test");
        java.util.logging.Logger.getLogger("javafx.scene.Node").info("noise");
        log.close();
        assertFalse(log.isOpen());
        log.line("GİRDİ", "ignored after close");

        String text = read(log.file());
        assertTrue(text.contains("GİRDİ  tuş 1"), text);
        assertTrue(text.contains("LOG    AppContext: Duraklatıldı: test"), text);
        assertFalse(text.contains("ignored"), text);
        assertFalse(text.contains("noise"), text);
        assertTrue(text.lines().allMatch(l -> l.matches("\\d\\d:\\d\\d:\\d\\d\\.\\d{3}  .*")), text);
    }

    @Test
    void keepsOnlyNewestFiles() throws Exception {
        Files.createDirectories(dir);
        for (int i = 0; i < SessionLog.KEEP_FILES + 5; i++) {
            Files.writeString(dir.resolve(String.format("session-20200101-0000%02d.log", i)), "x");
        }
        SessionLog log = new SessionLog(dir, System::currentTimeMillis);
        log.open();
        log.close();
        try (var files = Files.list(dir)) {
            List<String> names = files.map(p -> p.getFileName().toString()).sorted().toList();
            assertEquals(SessionLog.KEEP_FILES, names.size());
            assertTrue(names.contains(log.file().getFileName().toString()));
        }
    }

    @Test
    void realInputsAreTracedDryOnesAreNot() {
        List<String> traced = new ArrayList<>();
        List<String> dry = new ArrayList<>();
        InputProvider sink = new InputProvider() {
            @Override
            public void pressKey(KeyCode key) {
            }

            @Override
            public void releaseKey(KeyCode key) {
            }
        };
        DryRunInputProvider in = new DryRunInputProvider(sink, dry::add);
        in.setTrace(traced::add);
        in.tap(KeyCode.DIGIT_1);
        in.leftClick(812, 433);
        in.setDryRun(true);
        in.tap(KeyCode.F1);
        assertEquals(List.of("tuş 1", "sol tık (812, 433)"), traced);
        assertEquals(List.of("tuş F1"), dry);

        in.setDryRun(false);
        in.setTrace(s -> { throw new IllegalStateException("broken log"); });
        assertDoesNotThrow(() -> in.tap(KeyCode.DIGIT_2));
    }

    @Test
    void actionWorkerTracesStartEndAndAbort() throws Exception {
        FSM fsm = new FSM();
        fsm.transition(new Event.RunRequested());
        ActionQueue q = new ActionQueue(10);
        ActionWorker worker = new ActionWorker(fsm, q);
        List<String> trace = new CopyOnWriteArrayList<>();
        worker.setTrace(trace::add);
        worker.start();
        try {
            q.offer(new Action("potion-hp-DIGIT_1", 20, () -> { }));
            q.offer(new Action("farm-z", 5, () -> {
                throw new com.kotomate.core.action.ActionSteps.ActionAborted();
            }));
            long until = System.currentTimeMillis() + 3_000;
            while (trace.size() < 4 && System.currentTimeMillis() < until) Thread.sleep(10);
        } finally {
            worker.stop();
        }
        assertEquals("başladı potion-hp-DIGIT_1", trace.get(0));
        assertTrue(trace.get(1).matches("bitti potion-hp-DIGIT_1 \\(\\d+ ms\\)"), trace.toString());
        assertEquals("başladı farm-z", trace.get(2));
        assertTrue(trace.get(3).startsWith("kesildi farm-z"), trace.toString());
    }

    @Test
    void seenLineRoundsBarsAndNamesTarget() {
        Snapshot s = new Snapshot(1, 0, 10, 10, FSMState.MONITORING, Map.of("mp", 0.81, "hp", 0.414),
                null, "orc", 0);
        assertEquals("HP %40  MP %80  hedef orc", AppContext.seenLine(s));
        Snapshot none = new Snapshot(1, 0, 10, 10, FSMState.MONITORING, Map.of("hp", 1.0), null, null, 0);
        assertEquals("HP %100  hedef -", AppContext.seenLine(none));
    }
}
