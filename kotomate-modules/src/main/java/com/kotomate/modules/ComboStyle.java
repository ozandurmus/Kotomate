package com.kotomate.modules;

import com.kotomate.core.config.ProfileConfig.AsasConfig;
import com.kotomate.core.config.ProfileConfig.SkillSlot;
import com.kotomate.core.config.ProfileConfig.WarriorConfig;

import java.util.List;

/**
 * How a {@link MeleeComboModule} turn hits.
 *
 * @param rBeforeSkill R before the skill key (assassin: R, skill, R)
 * @param rAfterSkill  R presses after the skill key (warrior "2rr": 2)
 * @param rGapMs       wait before each R after the skill
 * @param rWhenIdle    with no skill ready, a turn still hits R
 * @param buffs        timed buffs; each one's {@code cooldownMs} is its re-cast interval
 * @param buffLeadMs   a buff is pressed this long before its interval is over
 */
public record ComboStyle(boolean rBeforeSkill, int rAfterSkill, long rGapMs, boolean rWhenIdle,
                         List<SkillSlot> buffs, long buffLeadMs) {
    public ComboStyle {
        rAfterSkill = Math.max(0, rAfterSkill);
        rGapMs = Math.max(0, rGapMs);
        buffs = buffs == null ? List.of() : List.copyOf(buffs);
        buffLeadMs = Math.max(0, buffLeadMs);
    }

    /** Assassin: (Z,) R, skill, R if {@code rAfterSkill} (key gap between all), Z/R when nothing is ready. */
    public static ComboStyle assassin(AsasConfig a) {
        return new ComboStyle(true, a.rAfterSkill() ? 1 : 0, a.keyGapMs(), true, List.of(), 0);
    }

    /** Warrior: (Z,) skill, then R {@code rCount} times {@code rGapMs} apart; timed buffs. */
    public static ComboStyle warrior(WarriorConfig w) {
        return new ComboStyle(false, w.rCount(), w.rGapMs(), w.rSpamIdle(), w.buffs(), WarriorConfig.BUFF_LEAD_MS);
    }
}
