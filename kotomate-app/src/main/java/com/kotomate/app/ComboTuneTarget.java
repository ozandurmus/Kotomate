package com.kotomate.app;

import com.kotomate.core.config.ProfileConfig;
import com.kotomate.core.config.ProfileConfig.AnimCancel;
import com.kotomate.core.config.ProfileConfig.AsasConfig;
import com.kotomate.core.config.ProfileConfig.OrderCombo;
import com.kotomate.core.config.ProfileConfig.Profile;
import com.kotomate.core.config.ProfileConfig.SkillSlot;
import com.kotomate.core.config.ProfileConfig.WarriorConfig;
import com.kotomate.modules.combatlog.ComboTuner.Knob;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Which timings "Oto-ayar" may change for the farm that is set up, their current values, and how a set of values
 * goes back into the profile. Warrior "Sıralı kombo" / "Animasyon iptal": the R after the skill (delay, gap,
 * count) and, without icon reading, the skills' wait (CD / tur süresi); Warrior priority list: the wait between
 * skills; Asas MRX: Atak hızı and the key gap; Asas classic: the wait after the skill. "Tek skill spam" has nothing
 * to tune.
 */
final class ComboTuneTarget {
    static final String CD = "cd";
    static final String SKILL_TO_R = "skillToR";
    static final String R_GAP = "rGap";
    static final String R_COUNT = "rCount";
    static final String CYCLE = "cycle";
    static final String SKILL_WAIT = "skillWait";
    static final String ATTACK = "attack";
    static final String MRX_GAP = "mrxGap";

    private ComboTuneTarget() {
    }

    /** The knobs in the order they are tried; empty when this farm has none. */
    static List<Knob> knobs(Profile p, AppContext.Melee m) {
        List<Knob> k = new ArrayList<>();
        if (m == AppContext.Melee.WARRIOR) {
            WarriorConfig w = p.warrior();
            boolean icons = w.combo().readCooldown();
            if (w.order().on()) {
                // Also with icon reading: an icon that does not darken is ignored and the CD timer decides.
                k.add(Knob.lower(CD, "Skill bekleme (CD)", 1_500, 200));
                k.add(Knob.lower(SKILL_TO_R, "Skill→R gecikmesi", 0, 20));
                k.add(Knob.lower(R_GAP, "R arası", 0, 20));
                k.add(Knob.choice(R_COUNT, "R sayısı", List.of(1L, 2L)));
            } else if (w.cancel().on()) {
                if (!icons) k.add(Knob.lower(CYCLE, "Tur süresi", AnimCancel.MIN_CYCLE_MS, 50));
                k.add(Knob.lower(SKILL_TO_R, "Skill→R gecikmesi", 0, 20));
                k.add(Knob.lower(R_GAP, "R arası", 0, 20));
                k.add(Knob.choice(R_COUNT, "R sayısı", List.of(1L, 2L)));
            } else if (!w.spamMode()) {
                k.add(Knob.lower(SKILL_WAIT, "Skiller arası", WarriorConfig.MIN_SKILL_WAIT_MS, 50));
            }
        } else if (m == AppContext.Melee.ASAS) {
            AsasConfig a = p.asas();
            if (a.mrx()) {
                k.add(Knob.lower(ATTACK, "Atak hızı", 300, 20));
                k.add(Knob.lower(MRX_GAP, "Tuş arası", 0, 10));
            } else {
                k.add(Knob.lower(SKILL_WAIT, "Skill sonrası", 100, 50));
            }
        }
        return k;
    }

    /** The current value of every knob of {@link #knobs}. */
    static Map<String, Long> values(Profile p, AppContext.Melee m) {
        Map<String, Long> v = new LinkedHashMap<>();
        if (m == AppContext.Melee.WARRIOR) {
            WarriorConfig w = p.warrior();
            AnimCancel c = w.cancel();
            v.put(CD, w.order().skills().stream().filter(SkillSlot::enabled).mapToLong(SkillSlot::cooldownMs).max()
                    .orElse(OrderCombo.DEFAULT_CD_MS));
            v.put(SKILL_TO_R, c.skillToRMs());
            v.put(R_GAP, c.rGapMs());
            v.put(R_COUNT, (long) c.rCount());
            v.put(CYCLE, c.cycleMs());
            v.put(SKILL_WAIT, w.combo().skillWaitMs());
        } else if (m == AppContext.Melee.ASAS) {
            AsasConfig a = p.asas();
            v.put(ATTACK, a.attackMs());
            v.put(MRX_GAP, a.mrxGapMs());
            v.put(SKILL_WAIT, a.skillWaitMs());
        }
        // Only this farm's knobs: a value set back must not touch anything else (e.g. other skills' CDs).
        java.util.Set<String> keys = new java.util.HashSet<>();
        for (Knob k : knobs(p, m)) keys.add(k.key());
        v.keySet().retainAll(keys);
        return v;
    }

    /** {@code p} with the values set (keys this farm does not know are ignored). */
    static Profile apply(Profile p, AppContext.Melee m, Map<String, Long> v) {
        if (m == AppContext.Melee.WARRIOR) {
            WarriorConfig w = p.warrior();
            AnimCancel c = w.cancel();
            AnimCancel nc = new AnimCancel(c.on(), v.getOrDefault(SKILL_TO_R, c.skillToRMs()),
                    (int) (long) v.getOrDefault(R_COUNT, (long) c.rCount()), v.getOrDefault(R_GAP, c.rGapMs()),
                    v.getOrDefault(CYCLE, c.cycleMs()), c.rWhileWaiting());
            OrderCombo o = w.order();
            List<SkillSlot> skills = o.skills();
            if (v.containsKey(CD)) {
                long cd = v.get(CD);
                skills = new ArrayList<>();
                for (SkillSlot s : o.skills()) {
                    skills.add(s.enabled() ? new SkillSlot(s.name(), s.barKey(), s.slotKey(), cd, true) : s);
                }
            }
            OrderCombo no = new OrderCombo(o.on(), skills, o.skipNotReady(), o.rWhileWaiting(), o.rMs());
            AsasConfig combo = v.containsKey(SKILL_WAIT) ? w.combo().withSkillWaitMs(v.get(SKILL_WAIT)) : w.combo();
            return p.withWarrior(w.withCancel(nc).withOrder(no).withCombo(combo));
        }
        if (m == AppContext.Melee.ASAS) {
            AsasConfig a = p.asas();
            AsasConfig n = a.withMrx(a.mrx(), v.getOrDefault(ATTACK, a.attackMs()), a.rRepeatMs(), a.rSpam(),
                    v.getOrDefault(MRX_GAP, a.mrxGapMs()));
            if (v.containsKey(SKILL_WAIT)) n = n.withSkillWaitMs(v.get(SKILL_WAIT));
            return p.withAsas(n);
        }
        return p;
    }

    /** "Skill→R gecikmesi 40 · R sayısı 1" for the knobs of this farm. */
    static String describe(List<Knob> knobs, Map<String, Long> v) {
        StringBuilder sb = new StringBuilder();
        for (Knob k : knobs) {
            Long x = v.get(k.key());
            if (x == null) continue;
            if (!sb.isEmpty()) sb.append(" · ");
            sb.append(k.label()).append(' ').append(x);
        }
        return sb.toString();
    }
}
