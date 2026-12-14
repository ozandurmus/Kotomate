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
 * @param spam         non-null: "Tek skill spam" instead of the priority list
 * @param sequence     keys pressed one after the other on request ("Yere Vur"); enabled ones only
 * @param sequenceGapMs wait after each key of the sequence
 * @param sequenceEveryMs the sequence also starts on its own this often while attacking (0: never)
 */
public record ComboStyle(boolean rBeforeSkill, int rAfterSkill, long rGapMs, boolean rWhenIdle,
                         List<SkillSlot> buffs, long buffLeadMs, Spam spam, List<SkillSlot> sequence,
                         long sequenceGapMs, long sequenceEveryMs) {
    /** One attack skill pressed every {@code skillMs}, R every {@code rMs}, Z (when on) every {@code zMs}. */
    public record Spam(SkillSlot attack, long skillMs, long rMs, long zMs) {
        public Spam {
            skillMs = Math.max(1, skillMs);
            rMs = Math.max(1, rMs);
            zMs = Math.max(0, zMs);
        }
    }

    public ComboStyle {
        rAfterSkill = Math.max(0, rAfterSkill);
        rGapMs = Math.max(0, rGapMs);
        buffs = buffs == null ? List.of() : List.copyOf(buffs);
        buffLeadMs = Math.max(0, buffLeadMs);
        sequence = sequence == null ? List.of() : List.copyOf(sequence);
        sequenceGapMs = Math.max(0, sequenceGapMs);
        sequenceEveryMs = Math.max(0, sequenceEveryMs);
    }

    public ComboStyle(boolean rBeforeSkill, int rAfterSkill, long rGapMs, boolean rWhenIdle, List<SkillSlot> buffs,
                      long buffLeadMs) {
        this(rBeforeSkill, rAfterSkill, rGapMs, rWhenIdle, buffs, buffLeadMs, null, List.of(), 0, 0);
    }

    /** Assassin: (Z,) R, skill, R if {@code rAfterSkill} (key gap between all), Z/R when nothing is ready. */
    public static ComboStyle assassin(AsasConfig a) {
        return new ComboStyle(true, a.rAfterSkill() ? 1 : 0, a.keyGapMs(), true, List.of(), 0);
    }

    /**
     * Warrior: either the attack skill and R spammed at their own rates, or (Z,) skill then R {@code rCount} times
     * {@code rGapMs} apart; timed buffs and the "Yere Vur" sequence in both modes.
     */
    public static ComboStyle warrior(WarriorConfig w) {
        Spam spam = w.spamMode() ? new Spam(new SkillSlot("Atak", w.attackBar(), w.attackSlot(), 0, true),
                w.spamSkillMs(), w.spamRMs(), w.spamZMs()) : null;
        return new ComboStyle(false, w.rCount(), w.rGapMs(), w.rSpamIdle(), w.buffs(), WarriorConfig.BUFF_LEAD_MS,
                spam, w.yereVur(), w.yereVurGapMs(), w.yereVurEveryS() * 1_000L);
    }
}
