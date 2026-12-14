package com.kotomate.test;

import com.kotomate.app.AppContext;
import com.kotomate.core.config.ProfileConfig;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class MinorWithFarmTest {
    private static ProfileConfig.Profile melee(boolean farmOn, boolean minorOn, boolean link) {
        ProfileConfig.Profile p = ProfileConfig.defaultProfile();
        ProfileConfig.SupplyConfig s = p.supply();
        return p.withAsas(p.asas().withActive(true))
                .withFarm(p.farm().withEnabled(farmOn))
                .withSupply(s.withMinor(s.minor().withEnabled(minorOn), s.minorMinMp()).withMinorWithFarm(link));
    }

    @Test
    void minorFollowsTheMeleeFarmOnlyWithTheOption() {
        ProfileConfig.Profile off = melee(false, false, true);
        ProfileConfig.Profile on = AppContext.linkMinor(off, melee(true, false, true));
        assertTrue(on.supply().minor().enabled());
        ProfileConfig.Profile stopped = AppContext.linkMinor(on, on.withFarm(on.farm().withEnabled(false)));
        assertFalse(stopped.supply().minor().enabled());

        // Option off: the minor potion is left alone.
        assertFalse(AppContext.linkMinor(melee(false, false, false), melee(true, false, false))
                .supply().minor().enabled());
        // No farm change (e.g. the minor switched by hand while farming): left alone.
        ProfileConfig.Profile handOff = melee(true, false, true);
        assertFalse(AppContext.linkMinor(melee(true, true, true), handOff).supply().minor().enabled());
        // Mage: not a melee combo, left alone.
        ProfileConfig.Profile mageOff = melee(false, false, true);
        mageOff = mageOff.withAsas(mageOff.asas().withActive(false));
        ProfileConfig.Profile mageOn = mageOff.withFarm(mageOff.farm().withEnabled(true));
        assertFalse(AppContext.linkMinor(mageOff, mageOn).supply().minor().enabled());
    }

    @Test
    void minorOptionSurvivesSaveAndLoad(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("profile.properties");
        ProfileConfig.Profile p = melee(false, false, true);
        ProfileConfig.save(p, file);
        assertTrue(ProfileConfig.load(file).supply().minorWithFarm());
        assertFalse(ProfileConfig.defaultProfile().supply().minorWithFarm());
    }
}
