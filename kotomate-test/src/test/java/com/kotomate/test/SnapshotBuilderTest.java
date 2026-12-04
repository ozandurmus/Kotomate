package com.kotomate.test;

import com.kotomate.core.fsm.FSMState;
import com.kotomate.core.snapshot.Snapshot;
import com.kotomate.core.snapshot.SnapshotBuilder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.Locale;

import static org.junit.jupiter.api.Assertions.*;

class SnapshotBuilderTest {
    private final Locale prev = Locale.getDefault();

    @AfterEach
    void restoreLocale() {
        Locale.setDefault(prev);
    }

    @Test
    void barFillRatioPreservedUnderTurkishLocale() {
        Locale.setDefault(Locale.forLanguageTag("tr-TR"));
        Snapshot s = assertDoesNotThrow(() -> SnapshotBuilder.frame(0, 100, 50).barFillRatio(0.35).build());
        assertEquals(0.35, s.barFillRatio(), 0.0);
    }

    @Test
    void barFillRatioClampedToUnitInterval() {
        assertEquals(1.0, SnapshotBuilder.frame(0, 10, 10).barFillRatio(1.7).build().barFillRatio(), 0.0);
        assertEquals(0.0, SnapshotBuilder.frame(0, 10, 10).barFillRatio(-0.4).build().barFillRatio(), 0.0);
    }

    @Test
    void defaultsAndFrameFields() {
        Snapshot s = SnapshotBuilder.frame(3, 640, 480).build();
        assertEquals(3, s.frameIndex());
        assertEquals(640, s.width());
        assertEquals(480, s.height());
        assertEquals(1.0, s.barFillRatio(), 0.0);
        assertEquals(FSMState.IDLE, s.state());
        assertNull(s.lastAnchor());
        assertNull(s.lastTemplate());
        assertEquals(0, s.queuedActions());
    }

    @Test
    void anchorTemplateQueuedAndState() {
        Snapshot s = SnapshotBuilder.frame(1, 10, 10)
                .addAnchorHit("first")
                .addAnchorHit("second")
                .templateHit("farm")
                .queuedActions(4)
                .state(FSMState.MONITORING)
                .build();
        assertEquals("first", s.lastAnchor());
        assertEquals("farm", s.lastTemplate());
        assertEquals(4, s.queuedActions());
        assertEquals(FSMState.MONITORING, s.state());
    }
}
