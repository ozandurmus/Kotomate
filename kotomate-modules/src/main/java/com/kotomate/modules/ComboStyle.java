package com.kotomate.modules;

import com.kotomate.core.config.ProfileConfig.ArcherConfig;
import com.kotomate.core.config.ProfileConfig.AsasConfig;
import com.kotomate.core.config.ProfileConfig.BuffConfig;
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
 * @param buffGroups   group of each buff by index ("" none): buffs of one group are one effect
 * @param buffProbe    snapshot probe prefix of the buff icons (prefix + index = similarity of that buff's icon in
 *                     the buff area); a buff with such a reading is pressed when its icon is missing, not on its
 *                     timer. Null: timers only
 * @param buffThreshold similarity from which a buff icon counts as shown
 * @param cancel       non-null: "Animasyon iptal" turns (wins over {@code spam})
 * @param mrx          non-null: MRX rhythm for the priority list (skill, then R repeated until the next skill)
 * @param perPageIcons skill icons are learned per bar page (F1, F2 ...) and read for the page that is showing;
 *                     false: one learned bar, read only for skills on the "read bar"
 * @param archer       non-null: archer turns (Z, skill, W+S animation cancel); wins over every other mode
 * @param ordered      non-null: "Sıralı kombo" (skills in list order, each when ready, R after each); wins over
 *                     {@code cancel}, {@code spam} and the priority list
 */
public record ComboStyle(boolean rBeforeSkill, int rAfterSkill, long rGapMs, boolean rWhenIdle,
                         List<SkillSlot> buffs, long buffLeadMs, Spam spam, List<SkillSlot> sequence,
                         long sequenceGapMs, long sequenceEveryMs, List<String> buffGroups, String buffProbe,
                         double buffThreshold, Cancel cancel, Mrx mrx, boolean perPageIcons,
                         Archer archer, Ordered ordered) {
    /**
     * "Sıralı kombo": the enabled {@code skills} in order, each when its cooldown is over; after each skill
     * {@code skillToRMs} then R {@code rCount} times {@code rGapMs} apart. While the next one is not ready R every
     * {@code rMs} ({@code rWhileWaiting}), or with {@code skipNotReady} the next ready one in order instead. Z (when
     * on) at most every {@code zMs}.
     */
    public record Ordered(List<SkillSlot> skills, long skillToRMs, int rCount, long rGapMs, boolean rWhileWaiting,
                          long rMs, boolean skipNotReady, long zMs) {
        public Ordered {
            skills = skills == null ? List.of() : List.copyOf(skills);
            skillToRMs = Math.max(0, skillToRMs);
            rCount = Math.max(0, rCount);
            rGapMs = Math.max(0, rGapMs);
            rMs = Math.max(20, rMs);
            zMs = Math.max(0, zMs);
        }
    }

    public ComboStyle(boolean rBeforeSkill, int rAfterSkill, long rGapMs, boolean rWhenIdle, List<SkillSlot> buffs,
                      long buffLeadMs, Spam spam, List<SkillSlot> sequence, long sequenceGapMs, long sequenceEveryMs,
                      List<String> buffGroups, String buffProbe, double buffThreshold, Cancel cancel, Mrx mrx,
                      boolean perPageIcons, Archer archer) {
        this(rBeforeSkill, rAfterSkill, rGapMs, rWhenIdle, buffs, buffLeadMs, spam, sequence, sequenceGapMs,
                sequenceEveryMs, buffGroups, buffProbe, buffThreshold, cancel, mrx, perPageIcons, archer, null);
    }

    /**
     * MRX rhythm: (Z,) R, skill, {@code gapMs} apart, then the next turn {@code attackMs} after the skill press;
     * meanwhile R every {@code rMs} with {@code rSpam}. With no skill ready: (Z,) R and the same wait.
     */
    public record Mrx(long attackMs, long rMs, boolean rSpam, long gapMs) {
        public Mrx {
            attackMs = Math.max(100, attackMs);
            rMs = Math.max(1, rMs);
            gapMs = Math.max(0, gapMs);
        }
    }

    /**
     * Archer turn: (Z,) the first ready skill, {@code gapMs} apart; with {@code cancel}, {@code wsDelayMs} after the
     * skill W held {@code holdMs}, {@code wsGapMs} later S held the same {@code holdMs} (ends in place); the next
     * turn {@code attackMs} after the skill press.
     */
    public record Archer(long gapMs, boolean cancel, long wsDelayMs, long holdMs, long wsGapMs, long attackMs) {
        public Archer {
            gapMs = Math.max(0, gapMs);
            wsDelayMs = Math.max(0, wsDelayMs);
            holdMs = Math.max(1, holdMs);
            wsGapMs = Math.max(0, wsGapMs);
            attackMs = Math.max(100, attackMs);
        }
    }

    /**
     * One attack skill, {@code skillToRMs} later R {@code rCount} times {@code rGapMs} apart, then the next skill
     * press once the skill is ready again (its icon when read, else {@code cycleMs} after the press); Z (when on)
     * at most every {@code zMs}.
     */
    public record Cancel(SkillSlot attack, long skillToRMs, int rCount, long rGapMs, long cycleMs,
                         boolean rWhileWaiting, long zMs) {
    }

    /** One attack skill pressed every {@code skillMs}, R every {@code rMs}, Z (when on) every {@code zMs}. */
    public record Spam(SkillSlot attack, long skillMs, long rMs, long zMs) {
        public Spam {
            skillMs = Math.max(1, skillMs);
            rMs = Math.max(1, rMs);
            zMs = Math.max(0, zMs);
        }
    }

    public ComboStyle(boolean rBeforeSkill, int rAfterSkill, long rGapMs, boolean rWhenIdle, List<SkillSlot> buffs,
                      long buffLeadMs, Spam spam, List<SkillSlot> sequence, long sequenceGapMs, long sequenceEveryMs,
                      List<String> buffGroups, String buffProbe, double buffThreshold, Cancel cancel) {
        this(rBeforeSkill, rAfterSkill, rGapMs, rWhenIdle, buffs, buffLeadMs, spam, sequence, sequenceGapMs,
                sequenceEveryMs, buffGroups, buffProbe, buffThreshold, cancel, null, false, null, null);
    }

    public ComboStyle {
        rAfterSkill = Math.max(0, rAfterSkill);
        rGapMs = Math.max(0, rGapMs);
        buffs = buffs == null ? List.of() : List.copyOf(buffs);
        buffLeadMs = Math.max(0, buffLeadMs);
        sequence = sequence == null ? List.of() : List.copyOf(sequence);
        sequenceGapMs = Math.max(0, sequenceGapMs);
        sequenceEveryMs = Math.max(0, sequenceEveryMs);
        buffGroups = buffGroups == null ? List.of() : List.copyOf(buffGroups);
    }

    public ComboStyle(boolean rBeforeSkill, int rAfterSkill, long rGapMs, boolean rWhenIdle, List<SkillSlot> buffs,
                      long buffLeadMs, Spam spam, List<SkillSlot> sequence, long sequenceGapMs, long sequenceEveryMs,
                      List<String> buffGroups, String buffProbe, double buffThreshold) {
        this(rBeforeSkill, rAfterSkill, rGapMs, rWhenIdle, buffs, buffLeadMs, spam, sequence, sequenceGapMs,
                sequenceEveryMs, buffGroups, buffProbe, buffThreshold, null);
    }

    public ComboStyle(boolean rBeforeSkill, int rAfterSkill, long rGapMs, boolean rWhenIdle, List<SkillSlot> buffs,
                      long buffLeadMs, Spam spam, List<SkillSlot> sequence, long sequenceGapMs, long sequenceEveryMs) {
        this(rBeforeSkill, rAfterSkill, rGapMs, rWhenIdle, buffs, buffLeadMs, spam, sequence, sequenceGapMs,
                sequenceEveryMs, List.of(), null, 1.0, null);
    }

    /** Group of buff {@code i} ("" = none). */
    public String buffGroup(int i) {
        return i < buffGroups.size() ? buffGroups.get(i) : "";
    }

    public ComboStyle(boolean rBeforeSkill, int rAfterSkill, long rGapMs, boolean rWhenIdle, List<SkillSlot> buffs,
                      long buffLeadMs) {
        this(rBeforeSkill, rAfterSkill, rGapMs, rWhenIdle, buffs, buffLeadMs, null, List.of(), 0, 0);
    }

    /**
     * Assassin: MRX rhythm when on (see {@link Mrx}), else (Z,) R, skill, R if {@code rAfterSkill} (key gap between
     * all), Z/R when nothing is ready. Skill icons are read per bar page.
     */
    public static ComboStyle assassin(AsasConfig a) {
        return assassin(a, null);
    }

    private static Mrx mrx(AsasConfig a) {
        return a.mrx() ? new Mrx(a.attackMs(), a.rRepeatMs(), a.rSpam(), a.mrxGapMs()) : null;
    }

    /** Snapshot probe prefix of the assassin buff icons: asas.buff.0, asas.buff.1 ... */
    public static final String ASAS_BUFF_PROBE = "asas.buff.";

    /** Assassin turn plus its buffs (icon detection or re-cast interval); null buffs: none. */
    public static ComboStyle assassin(AsasConfig a, BuffConfig buffs) {
        if (buffs == null) {
            return new ComboStyle(true, a.rAfterSkill() ? 1 : 0, a.keyGapMs(), true, List.of(), 0, null, List.of(),
                    0, 0, List.of(), null, 1.0, null, mrx(a), true, null);
        }
        return new ComboStyle(true, a.rAfterSkill() ? 1 : 0, a.keyGapMs(), true, buffs.buffs(),
                WarriorConfig.BUFF_LEAD_MS, null, List.of(), 0, 0, buffs.detect().groups(), ASAS_BUFF_PROBE,
                buffs.detect().threshold(), null, mrx(a), true, null);
    }

    /** Snapshot probe prefix of the warrior buff icons: warrior.buff.0, warrior.buff.1 ... */
    public static final String WARRIOR_BUFF_PROBE = "warrior.buff.";

    /**
     * Warrior: "Sıralı kombo" (skills in order, each when ready, R after each), "Animasyon iptal" (skill, R to cancel, wait until ready), the attack skill and R spammed at their own
     * rates, or (Z,) skill then R {@code rCount} times {@code rGapMs} apart; buffs and the "Yere Vur" sequence in
     * every mode.
     */
    public static ComboStyle warrior(WarriorConfig w) {
        SkillSlot attack = new SkillSlot("Atak", w.attackBar(), w.attackSlot(), 0, true);
        var c = w.cancel();
        var o = w.order();
        if (o.on()) {
            Ordered ord = new Ordered(o.skills(), c.skillToRMs(), c.rCount(), c.rGapMs(), o.rWhileWaiting(), o.rMs(),
                    o.skipNotReady(), w.spamZMs());
            return new ComboStyle(false, w.rCount(), w.rGapMs(), w.rSpamIdle(), w.buffs(), WarriorConfig.BUFF_LEAD_MS,
                    null, w.yereVur(), w.yereVurGapMs(), w.yereVurEveryS() * 1_000L, w.detect().groups(),
                    WARRIOR_BUFF_PROBE, w.detect().threshold(), null, null, false, null, ord);
        }
        Cancel cancel = c.on() ? new Cancel(attack, c.skillToRMs(), c.rCount(), c.rGapMs(), c.cycleMs(),
                c.rWhileWaiting(), w.spamZMs()) : null;
        Spam spam = cancel == null && w.spamMode() ? new Spam(attack, w.spamSkillMs(), w.spamRMs(), w.spamZMs())
                : null;
        return new ComboStyle(false, w.rCount(), w.rGapMs(), w.rSpamIdle(), w.buffs(), WarriorConfig.BUFF_LEAD_MS,
                spam, w.yereVur(), w.yereVurGapMs(), w.yereVurEveryS() * 1_000L, w.detect().groups(),
                WARRIOR_BUFF_PROBE, w.detect().threshold(), cancel);
    }

    /** Snapshot probe prefix of the archer buff icons: archer.buff.0, archer.buff.1 ... */
    public static final String ARCHER_BUFF_PROBE = "archer.buff.";

    /** Archer: Z (option), skill, W+S cancel (option), Atak hızı from the skill; icons per bar page; its buffs. */
    public static ComboStyle archer(ArcherConfig a) {
        AsasConfig c = a.combo();
        Archer ar = new Archer(c.mrxGapMs(), a.cancel(), a.wsDelayMs(), a.holdMs(), a.wsGapMs(), c.attackMs());
        return new ComboStyle(false, 0, c.mrxGapMs(), false, a.buffs().buffs(), WarriorConfig.BUFF_LEAD_MS, null,
                List.of(), 0, 0, a.buffs().detect().groups(), ARCHER_BUFF_PROBE, a.buffs().detect().threshold(),
                null, null, true, ar);
    }
}
