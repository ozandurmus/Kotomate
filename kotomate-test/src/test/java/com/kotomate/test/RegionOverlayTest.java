package com.kotomate.test;

import com.kotomate.app.RegionOverlay;
import com.kotomate.app.RegionOverlay.OverlayBox;
import com.kotomate.core.config.BarSpec;
import com.kotomate.core.config.ProfileConfig;
import com.kotomate.core.config.ProfileConfig.FarmConfig;
import com.kotomate.core.config.ProfileConfig.Profile;
import com.kotomate.core.config.ProfileConfig.Rect;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RegionOverlayTest {

    private static Profile profile(Rect target) {
        Profile base = ProfileConfig.defaultProfile();
        BarSpec hp = new BarSpec("hp", 10, 20, 100, 12, 0, 20, 0.5, 0.5);
        BarSpec mp = new BarSpec("mp", 30, 40, 90, 8, 200, 240, 0.5, 0.5);
        FarmConfig f = base.farm();
        FarmConfig farm = new FarmConfig(f.enabled(), f.zEnabled(), f.zSpeedMs(), f.skillSpeedMs(),
                f.requireTargetMatch(), target, f.skills(), f.mobs());
        return new Profile(base.mainSkillBar(), hp, mp, base.hpPot(), base.mpPot(),
                base.critGuardEnabled(), base.critThreshold(), base.critAction(), farm);
    }

    @Test
    void nullProfileYieldsNoBoxes() {
        assertTrue(RegionOverlay.computeBoxes(null).isEmpty());
    }

    @Test
    void barsOnlyYieldsHpAndMp() {
        List<OverlayBox> boxes = RegionOverlay.computeBoxes(profile(null));
        assertEquals(List.of(
                new OverlayBox("HP", 10, 20, 100, 12, "#EF4444"),
                new OverlayBox("MP", 30, 40, 90, 8, "#3B82F6")), boxes);
    }

    @Test
    void targetRegionAddsHedefBox() {
        List<OverlayBox> boxes = RegionOverlay.computeBoxes(profile(new Rect(50, 60, 200, 24)));
        assertEquals(3, boxes.size());
        assertEquals(new OverlayBox("HP", 10, 20, 100, 12, "#EF4444"), boxes.get(0));
        assertEquals(new OverlayBox("MP", 30, 40, 90, 8, "#3B82F6"), boxes.get(1));
        assertEquals(new OverlayBox("HEDEF", 50, 60, 200, 24, "#22C55E"), boxes.get(2));
    }
}
