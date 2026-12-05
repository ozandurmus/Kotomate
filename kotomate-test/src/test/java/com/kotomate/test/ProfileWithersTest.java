package com.kotomate.test;

import com.kotomate.app.MainWorker;
import com.kotomate.core.action.ActionQueue;
import com.kotomate.core.config.ProfileConfig;
import com.kotomate.core.config.ProfileConfig.FarmConfig;
import com.kotomate.core.config.ProfileConfig.Point2D;
import com.kotomate.core.config.ProfileConfig.Profile;
import com.kotomate.core.config.ProfileConfig.Rect;
import com.kotomate.core.config.ProfileConfig.TpConfig;
import com.kotomate.core.fsm.FSM;
import com.kotomate.core.snapshot.SnapshotPublisher;
import com.kotomate.vision.VisionEngine;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** withX copy methods change exactly one field; the MainWorker builder validates required collaborators. */
class ProfileWithersTest {

    @Test
    void profileWithersChangeOnlyTheirField() {
        Profile p = ProfileConfig.defaultProfile();
        Profile q = p.withCritThreshold(0.42).withMainSkillBar("F3");
        assertEquals(0.42, q.critThreshold());
        assertEquals("F3", q.mainSkillBar());
        assertEquals(new Profile("F3", p.hpBar(), p.mpBar(), p.hpPot(), p.mpPot(), p.critGuardEnabled(), 0.42,
                p.critAction(), p.farm(), p.tp()), q);
        assertEquals(p.hpPot().withThreshold(0.7).threshold(), 0.7);
        assertEquals(p.hpPot().barKey(), p.hpPot().withThreshold(0.7).barKey());
    }

    @Test
    void farmAndTpWithersKeepListsAndOtherFields() {
        FarmConfig f = ProfileConfig.defaultProfile().farm();
        FarmConfig g = f.withNovaPoints(List.of(new Point2D(1, 2))).withZSpeedMs(777);
        assertEquals(List.of(new Point2D(1, 2)), g.novaPoints());
        assertEquals(777, g.zSpeedMs());
        assertEquals(f.skills(), g.skills());
        assertEquals(f.enabled(), g.enabled());

        TpConfig t = ProfileConfig.defaultTpConfig();
        TpConfig u = t.withChatRegion(new Rect(1, 2, 3, 4)).withSlot("F2", "DIGIT_5");
        assertEquals(new Rect(1, 2, 3, 4), u.chatRegion());
        assertEquals("F2", u.tpBarKey());
        assertEquals("DIGIT_5", u.tpSlotKey());
        assertEquals(t.triggerWords(), u.triggerWords());
    }

    @Test
    void mainWorkerBuilderRequiresCollaborators() {
        assertThrows(IllegalArgumentException.class, () -> MainWorker.builder(null, new VisionEngine(), new FSM(),
                new ActionQueue(4), new SnapshotPublisher()));
        assertNotNull(MainWorker.builder(new MockCaptureSource(2, 2, new byte[12]), new VisionEngine(), new FSM(),
                new ActionQueue(4), new SnapshotPublisher()).pollIntervalMs(5).build());
    }
}
