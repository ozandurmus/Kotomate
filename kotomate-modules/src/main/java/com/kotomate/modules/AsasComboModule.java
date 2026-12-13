package com.kotomate.modules;

import com.kotomate.core.action.Action;
import com.kotomate.core.action.ActionQueue;
import com.kotomate.core.action.ActionSteps;
import com.kotomate.core.config.ProfileConfig.AsasConfig;
import com.kotomate.core.config.ProfileConfig.FarmConfig;
import com.kotomate.core.config.ProfileConfig.MobTarget;
import com.kotomate.core.config.ProfileConfig.SkillSlot;
import com.kotomate.core.snapshot.Snapshot;
import com.kotomate.input.InputProvider;
import com.kotomate.input.KeyCode;

import com.kotomate.core.config.ProfileConfig.Point2D;
import com.kotomate.core.logging.Log;
import com.kotomate.core.nav.Coord;

import java.util.BitSet;
import java.util.Optional;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.LongConsumer;
import java.util.function.Supplier;

/**
 * Assassin farm. Every turn is one action: Z (optional), R, the first skill in priority order whose own cooldown is
 * over, R again (optional), then the skill wait. Skills used up wait for their cooldown while the next ready one is
 * pressed, so over time the turn always picks a skill that is ready. With no skill ready the turn is Z/R only. The
 * waits run inside the action, so the rhythm does not depend on the poll; a potion queued meanwhile still runs
 * during a wait. With "only selected mobs" on, Z is never part of an attack turn: Z is pressed on its own while no
 * wanted nameplate is seen, and the attack starts only once a frame taken after that Z shows a wanted mob, so a
 * wrong mob picked by Z is never hit. Exception (defence): when HP drops, an unlisted mob is attacking the
 * character; it is selected with Z and fought until its nameplate disappears or changes (see {@link #defend}).
 */
public final class AsasComboModule implements AutomationModule {
    /** A turn that never reported back (queue cleared, worker stopped) frees the module after this long. */
    static final long STUCK_MS = 8_000;
    /** After a Z, frames older than this may still show the previous target's nameplate. */
    static final long TARGET_SETTLE_MS = 400;
    /** An HP drop of at least this much (of the bar) counts as a hit; smaller changes are bar-reading noise. */
    static final double HIT_DROP = 0.02;
    /** Nameplates sharing less than this of their text pixels belong to different targets. */
    static final double SAME_PLATE = 0.5;
    /** Fewer text pixels than this: no target selected. */
    static final int MIN_PLATE_PIXELS = 15;
    /** A locked defence with no HP lost for this long ends even if the nameplate still looks the same. */
    static final long DEFENCE_MAX_IDLE_MS = 15_000;
    /** How often the position is read while nothing is wrong (it is read every tick while walking back). */
    static final long COORD_CHECK_MS = 500;
    /** Close enough to the farm centre to stop walking (game units). */
    static final int HOME_ARRIVE = 2;
    /** A walk back that takes longer than this is given up (stuck behind something). */
    static final long RETURN_TIMEOUT_MS = 60_000;

    private final InputProvider input;
    private final Supplier<FarmConfig> farmSupplier;
    private final Supplier<AsasConfig> asasSupplier;
    private final int priority;
    private final LongConsumer pause;
    private final Map<String, Long> skillLastAt = new HashMap<>();
    private volatile boolean busy;
    private long busySince;
    private Long lastSearchZ;
    private double hpRef = Double.NaN;
    private boolean dropSeen;
    private Long lastHitAt;
    private volatile Supplier<BitSet> plate;
    private boolean inDefence;
    private BitSet lock;
    private Long defenceZAt;
    private volatile Supplier<Optional<Coord>> coords;
    private volatile Walker walker;
    private boolean returning;
    private long returnStart;
    private Long lastCoordCheck;

    public AsasComboModule(InputProvider input, Supplier<FarmConfig> farmSupplier, Supplier<AsasConfig> asasSupplier,
                           int priority, LongConsumer pause) {
        if (input == null) throw new IllegalArgumentException("input must not be null");
        if (farmSupplier == null) throw new IllegalArgumentException("farmSupplier must not be null");
        if (asasSupplier == null) throw new IllegalArgumentException("asasSupplier must not be null");
        this.input = input;
        this.farmSupplier = farmSupplier;
        this.asasSupplier = asasSupplier;
        this.priority = priority;
        this.pause = pause != null ? pause : RepairSwapModule::sleep;
    }

    public AsasComboModule(InputProvider input, Supplier<FarmConfig> farmSupplier, Supplier<AsasConfig> asasSupplier) {
        this(input, farmSupplier, asasSupplier, 10, RepairSwapModule::sleep);
    }

    @Override
    public String name() {
        return "AsasComboModule";
    }

    @Override
    public void evaluate(Snapshot snapshot, ActionQueue queue) {
        if (snapshot == null) throw new IllegalArgumentException("snapshot must not be null");
        if (queue == null) throw new IllegalArgumentException("queue must not be null");
        FarmConfig farm = farmSupplier.get();
        AsasConfig asas = asasSupplier.get();
        if (farm == null || asas == null || !farm.enabled() || !asas.active()) return;
        long now = snapshot.timestampMs();
        trackHits(snapshot, now);
        if (busy) {
            if (now - busySince < STUCK_MS) return;
            busy = false;
        }

        List<MobTarget> mobs = farm.mobs().stream().filter(MobTarget::enabled).toList();
        boolean gated = farm.requireTargetMatch() && !mobs.isEmpty();
        if (!gated) {
            endDefence();
            attackTurn(asas, now, queue, asas.zBeforeSkill());
            return;
        }
        String seen = snapshot.lastTemplate();
        boolean matched = seen != null && mobs.stream().anyMatch(m -> seen.equals(m.templateName()));
        if (matched) {
            endDefence();
            // The match may still be the previous target's nameplate: wait for a frame taken after the Z.
            if (lastSearchZ != null && now - lastSearchZ < TARGET_SETTLE_MS) return;
            // With the name check on, Z inside a turn would switch to an unchecked mob and R would hit it.
            attackTurn(asas, now, queue, false);
            return;
        }
        boolean hitRecently = lastHitAt != null && now - lastHitAt < asas.defendMs();
        if (asas.defendWhenHit() && (inDefence || hitRecently) && defend(asas, now, queue, hitRecently)) return;
        endDefence();
        if (leash(asas, now)) return;
        if (lastSearchZ != null && now - lastSearchZ < asas.searchZMs()) return;
        if (offer("asas-z", queue, steps -> input.tap(KeyCode.Z), now)) lastSearchZ = now;
    }

    /**
     * An unlisted mob is hitting the character. Z once (the nearest mob is the attacker), remember its nameplate,
     * then attack without Z for as long as the same nameplate is shown. The defence ends at once when the nameplate
     * goes away (the mob died) or changes. Without a nameplate reader it lasts until no HP was lost for
     * {@code defendMs}; with one, {@code defendMs} only ends a defence whose nameplate could not be read.
     */
    private boolean defend(AsasConfig asas, long now, ActionQueue queue, boolean hitRecently) {
        inDefence = true;
        Supplier<BitSet> plates = plate;
        BitSet cur = plates == null ? null : plates.get();
        if (cur == null) { // no nameplate reader (or no target region set): time based
            if (!hitRecently) {
                endDefence();
                return false;
            }
            attackTurn(asas, now, queue, true);
            return true;
        }
        if (lock == null) {
            if (defenceZAt == null || now - defenceZAt >= Math.max(1_000, asas.searchZMs())) {
                if (!hitRecently) {
                    endDefence();
                    return false;
                }
                if (offer("asas-defend-z", queue, steps -> input.tap(KeyCode.Z), now)) defenceZAt = now;
                return true;
            }
            if (now - defenceZAt < TARGET_SETTLE_MS) return true;
            if (cur.cardinality() < MIN_PLATE_PIXELS) return true; // nothing selected yet: Z again later
            lock = cur;
        } else {
            if (cur.cardinality() < MIN_PLATE_PIXELS || similarity(lock, cur) < SAME_PLATE) {
                // The attacker died or another mob got selected: back to looking for the listed mobs right away.
                endDefence();
                lastHitAt = null;
                return false;
            }
            if (!hitRecently && (lastHitAt == null || now - lastHitAt >= DEFENCE_MAX_IDLE_MS)) {
                endDefence();
                lastHitAt = null;
                return false;
            }
        }
        attackTurn(asas, now, queue, false);
        return true;
    }

    /**
     * Keeps the character near the farm centre: with no fight going on, a character farther than the leash radius
     * from the centre walks back (click-to-move) until it is within {@link #HOME_ARRIVE}. Returns true while walking,
     * so no Z is pressed on the way (a listed mob or an attacker met on the way is still fought first).
     */
    private boolean leash(AsasConfig asas, long now) {
        Point2D c = asas.center();
        Supplier<Optional<Coord>> read = coords;
        Walker w = walker;
        if (c == null || read == null || w == null) {
            returning = false;
            return false;
        }
        if (!returning && lastCoordCheck != null && now - lastCoordCheck < COORD_CHECK_MS) return false;
        lastCoordCheck = now;
        Optional<Coord> cur = read.get();
        if (cur.isEmpty()) return returning;
        Coord home = new Coord(c.x(), c.y());
        double d = cur.get().distance(home);
        if (!returning && d > asas.leashRadius()) {
            returning = true;
            returnStart = now;
            Log.info("AsasComboModule", "Merkezden uzaklaşıldı (" + Math.round(d) + "), geri dönülüyor");
        }
        if (!returning) return false;
        if (d <= HOME_ARRIVE || now - returnStart > RETURN_TIMEOUT_MS) {
            if (d > HOME_ARRIVE) Log.warn("AsasComboModule", "Merkeze dönülemedi, farma devam");
            w.stop();
            returning = false;
            return false;
        }
        w.walkTo(cur.get(), home);
        return true;
    }

    /** Where the character is (coordinate text) and how it walks; both needed for the farm centre leash. */
    public void setHome(Supplier<Optional<Coord>> coords, Walker walker) {
        this.coords = coords;
        this.walker = walker;
    }

    /** True while walking back to the farm centre. */
    public boolean returning() {
        return returning;
    }

    private void endDefence() {
        inDefence = false;
        lock = null;
        defenceZAt = null;
    }

    /** Share of the text pixels the two nameplates have in common (intersection over union). */
    static double similarity(BitSet a, BitSet b) {
        BitSet and = (BitSet) a.clone();
        and.and(b);
        BitSet or = (BitSet) a.clone();
        or.or(b);
        int union = or.cardinality();
        return union == 0 ? 1.0 : (double) and.cardinality() / union;
    }

    /**
     * Where the current target's nameplate text is: one bit per pixel of the target region that looks like name
     * text (empty when no target is selected), or null when it cannot be read (no target region set). Set by the
     * app; without it the defence is time based.
     */
    public void setTargetPlate(Supplier<BitSet> plate) {
        this.plate = plate;
    }

    /** One attack turn: (Z,) R, the first ready skill, (R,) skill wait; Z/R only when no skill is ready. */
    private void attackTurn(AsasConfig asas, long now, ActionQueue queue, boolean z) {
        SkillSlot skill = nextReady(asas.skills(), now);
        long gap = asas.keyGapMs();
        if (skill == null) {
            offer("asas-r", queue, steps -> {
                if (z) {
                    input.tap(KeyCode.Z);
                    steps.pause(gap);
                }
                input.tap(KeyCode.R);
                steps.pause(gap);
            }, now);
            return;
        }
        boolean rAfter = asas.rAfterSkill();
        long wait = asas.skillWaitMs();
        KeyCode bar = KeyCode.valueOf(skill.barKey());
        KeyCode slot = KeyCode.valueOf(skill.slotKey());
        boolean queued = offer("asas-" + skill.name(), queue, steps -> {
            if (z) {
                input.tap(KeyCode.Z);
                steps.pause(gap);
            }
            input.tap(KeyCode.R);
            steps.pause(gap);
            // Always select the skill's bar: a pot may have left another bar active.
            input.tap(bar);
            ActionSteps.abortIfInterrupted();
            input.tap(slot);
            if (rAfter) {
                steps.pause(gap);
                input.tap(KeyCode.R);
            }
            steps.pause(wait);
        }, now);
        // The cooldown starts only when the turn was really queued, so a full queue does not eat the skill; it is
        // counted from when the skill key goes out (after Z and R), so the skill is never pressed a little early.
        if (queued) skillLastAt.put(id(skill), now + (z ? gap : 0) + gap);
    }

    /**
     * Notes an HP drop (a mob hitting the character); a rise (potion, regeneration) moves the reference up. A drop
     * counts only when two readings in a row show it, and an empty reading (bar not found, e.g. right after start or
     * behind a window) is ignored, so one bad frame does not start a fight.
     */
    private void trackHits(Snapshot snapshot, long now) {
        java.util.OptionalDouble hp = snapshot.bar("hp");
        if (hp.isEmpty()) return;
        double v = hp.getAsDouble();
        if (v <= 0.01) return;
        if (Double.isNaN(hpRef) || v > hpRef) {
            hpRef = v;
            dropSeen = false;
        } else if (hpRef - v >= HIT_DROP) {
            if (dropSeen) {
                lastHitAt = now;
                hpRef = v;
                dropSeen = false;
            } else {
                dropSeen = true;
            }
        } else {
            dropSeen = false;
        }
    }

    /** True while fighting back against an unlisted attacker. */
    public boolean defending() {
        return inDefence;
    }

    /** First enabled skill in list order whose cooldown is over, or null. */
    SkillSlot nextReady(List<SkillSlot> skills, long now) {
        for (SkillSlot s : skills) {
            if (!s.enabled()) continue;
            Long last = skillLastAt.get(id(s));
            if (last == null || now - last >= s.cooldownMs()) return s;
        }
        return null;
    }

    private interface Turn {
        void run(ActionSteps steps);
    }

    private boolean offer(String id, ActionQueue queue, Turn turn, long now) {
        busy = true;
        busySince = now;
        ActionSteps steps = new ActionSteps(pause, queue, priority);
        boolean queued = queue.offer(new Action(id, priority, () -> {
            try {
                turn.run(steps);
            } finally {
                busy = false;
            }
        }));
        if (!queued) busy = false;
        return queued;
    }

    private static String id(SkillSlot s) {
        return s.name() + "|" + s.barKey() + "|" + s.slotKey();
    }
}
