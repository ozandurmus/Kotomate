package com.kotomate.modules.combatlog;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * "Oto-ayar": finds the fastest combo timings that do not make the skills sekme, by trying them while farming.
 * Every trial runs one set of values for a while and is measured from the combat log (damage per second and the
 * sekme + failed rate over the trial). The search, knob by knob in the given order:
 * <ol>
 *   <li>the first trial measures the current values (the baseline);</li>
 *   <li>a "lower" knob goes down one step per trial while the trial stays within the sekme limit; at the first
 *       trial over the limit (or at its minimum) it goes back to its last good value and the next knob starts;</li>
 *   <li>a "choice" knob (R count 1 / 2) tries each other value once and keeps the better.</li>
 * </ol>
 * A trial is within the limit when its sekme + failed rate is at most the limit, or at most the baseline's rate plus
 * the limit when the baseline itself is over it (the sekme the game always has, e.g. mobs dying under the skill,
 * is not the timings' fault). A trial with under {@link #LOW_DPS} of the baseline's damage per second (no mob,
 * looting, running) is run once more before it counts.
 * The best trial is the one with the most damage per second within the limit. Pure logic, no timing of its own:
 * the caller applies {@link #current()}, lets the farm run, and reports each finished trial with
 * {@link #finishTrial}. Not thread safe.
 */
public final class ComboTuner {
    /**
     * One setting to tune. A lower knob goes from its start value down by {@code step} to {@code min}; a choice
     * knob tries the values in {@code choices}.
     */
    public record Knob(String key, String label, long min, long step, List<Long> choices) {
        public Knob {
            step = Math.max(1, step);
            choices = choices == null ? List.of() : List.copyOf(choices);
        }

        public static Knob lower(String key, String label, long min, long step) {
            return new Knob(key, label, min, step, List.of());
        }

        public static Knob choice(String key, String label, List<Long> choices) {
            return new Knob(key, label, 0, 1, choices);
        }

        boolean isChoice() {
            return !choices.isEmpty();
        }
    }

    /** One finished trial: the values tried and what was measured. */
    public record Trial(int no, Map<String, Long> values, double dps, double sekmeRate, double skillsPerSec,
                        int skillUses, boolean ok) {
    }

    /** What a trial measured (differences of the session totals over the trial). */
    public record Measure(double dps, double sekmeRate, double skillsPerSec, int skillUses) {
        /**
         * The trial's numbers from two snapshots of the same {@link ComboStats} taken at its start and end;
         * {@code ms} is the trial's length.
         */
        public static Measure between(ComboStats.Snapshot a, ComboStats.Snapshot b, long ms) {
            double secs = Math.max(1, ms) / 1000.0;
            long uses = b.sessionSkillUses() - a.sessionSkillUses();
            long hits = b.sessionSkillHits() - a.sessionSkillHits();
            long failed = b.sessionFailed() - a.sessionFailed();
            long bad = b.sessionSekme() - a.sessionSekme() + failed;
            long attempts = uses > 0 ? uses : hits + failed;
            return new Measure((b.sessionDamage() - a.sessionDamage()) / secs,
                    attempts == 0 ? 0 : Math.min(1.0, (double) bad / attempts), attempts / secs, (int) attempts);
        }
    }

    /** A trial under this share of the baseline's damage per second is run once more (see the class comment). */
    static final double LOW_DPS = 0.3;

    private final List<Knob> knobs;
    private final double sekmeLimit;
    private final int minUses;
    private final Map<String, Long> original;
    private final Map<String, Long> good;
    private final Map<String, Long> current;
    private final List<Trial> trials = new ArrayList<>();
    private int knob = -1; // -1: baseline trial
    private int choiceAt;
    /** Value of the choice knob when its turn started (that one is not tried again). */
    private Long choiceBase;
    private double goodDps;
    private Double baselineSekme;
    private double baselineDps;
    private boolean repeated;
    private boolean done;

    /**
     * @param start      the current value of every knob
     * @param sekmeLimit highest acceptable sekme + failed rate (0..1)
     * @param minUses    a trial with fewer skill uses than this measured nothing (no mob): it is run again
     */
    public ComboTuner(List<Knob> knobs, Map<String, Long> start, double sekmeLimit, int minUses) {
        this.knobs = List.copyOf(knobs);
        this.sekmeLimit = sekmeLimit;
        this.minUses = Math.max(1, minUses);
        this.original = Collections.unmodifiableMap(new LinkedHashMap<>(start));
        this.good = new LinkedHashMap<>(start);
        this.current = new LinkedHashMap<>(start);
    }

    /** The values to run now. */
    public Map<String, Long> current() {
        return Collections.unmodifiableMap(new LinkedHashMap<>(current));
    }

    public Map<String, Long> original() {
        return original;
    }

    public boolean done() {
        return done;
    }

    public List<Trial> trials() {
        return List.copyOf(trials);
    }

    /** Sekme + failed rate of the baseline trial; null before it. */
    public Double baselineSekme() {
        return baselineSekme;
    }

    /** The sekme + failed rate a trial may have: the limit, or the baseline's rate plus the limit when higher. */
    public double limit() {
        return baselineSekme == null ? sekmeLimit : Math.max(sekmeLimit, baselineSekme + sekmeLimit);
    }

    /** The knob being tried now ("" for the baseline or when done). */
    public String phase() {
        if (done) return "bitti";
        if (knob < 0) return "başlangıç ölçümü";
        return knobs.get(knob).label();
    }

    /** Best trial within the limit (most damage per second); null when none was within it. */
    public Trial best() {
        Trial b = null;
        for (Trial t : trials) {
            if (t.ok() && (b == null || t.dps() > b.dps())) b = t;
        }
        return b;
    }

    /**
     * Reports the measurement of the trial that ran {@link #current()}; picks the next values. Returns false when
     * the trial measured too little (fewer than {@code minUses} skills) and is to be run again with the same
     * values.
     */
    public boolean finishTrial(Measure m) {
        if (done) return true;
        if (m.skillUses() < minUses) return false;
        if (baselineSekme != null && !repeated && m.dps() < baselineDps * LOW_DPS) {
            repeated = true;
            return false;
        }
        repeated = false;
        boolean ok = baselineSekme == null || m.sekmeRate() <= limit();
        trials.add(new Trial(trials.size() + 1, current(), m.dps(), m.sekmeRate(), m.skillsPerSec(), m.skillUses(),
                ok));
        if (knob < 0) {
            // Baseline: the values in use, the reference of the search (within the limit by definition).
            baselineSekme = m.sekmeRate();
            baselineDps = m.dps();
            goodDps = m.dps();
            nextKnob();
            return true;
        }
        Knob k = knobs.get(knob);
        if (k.isChoice()) {
            if (ok && m.dps() > goodDps) {
                good.putAll(current);
                goodDps = m.dps();
            }
            choiceAt++;
            if (!tryNextChoice(k)) nextKnob();
            return true;
        }
        if (ok) {
            good.putAll(current);
            goodDps = Math.max(goodDps, m.dps());
            if (!stepDown(k)) nextKnob();
        } else {
            current.putAll(good); // back one step
            nextKnob();
        }
        return true;
    }

    private void nextKnob() {
        current.clear();
        current.putAll(good);
        while (++knob < knobs.size()) {
            Knob k = knobs.get(knob);
            if (k.isChoice()) {
                choiceAt = 0;
                choiceBase = good.get(k.key());
                if (tryNextChoice(k)) return;
            } else if (stepDown(k)) {
                return;
            }
        }
        done = true;
        current.clear();
        current.putAll(good);
    }

    /** Lowers {@code k} one step from its good value; false when it is at its minimum (or unknown). */
    private boolean stepDown(Knob k) {
        Long v = good.get(k.key());
        if (v == null || v <= k.min()) return false;
        current.put(k.key(), Math.max(k.min(), v - k.step()));
        return true;
    }

    /** Sets the next untried choice of {@code k} that differs from its good value; false when none is left. */
    private boolean tryNextChoice(Knob k) {
        if (choiceBase == null) return false;
        while (choiceAt < k.choices().size()) {
            long c = k.choices().get(choiceAt);
            if (c != choiceBase) {
                current.clear();
                current.putAll(good);
                current.put(k.key(), c);
                return true;
            }
            choiceAt++;
        }
        return false;
    }
}
