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
 * wrong mob picked by Z is never hit. Exception (defence): while HP keeps dropping, a mob is attacking the
 * character, so the turns go on without the name check, with Z first (the nearest mob is the attacker), until no HP
 * has been lost for {@code defendMs}.
 */
public final class AsasComboModule implements AutomationModule {
    /** A turn that never reported back (queue cleared, worker stopped) frees the module after this long. */
    static final long STUCK_MS = 8_000;
    /** After a Z, frames older than this may still show the previous target's nameplate. */
    static final long TARGET_SETTLE_MS = 400;
    /** An HP drop of at least this much (of the bar) counts as a hit; smaller changes are bar-reading noise. */
    static final double HIT_DROP = 0.02;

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
    private Long lastHitAt;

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
        boolean defending = asas.defendWhenHit() && lastHitAt != null && now - lastHitAt < asas.defendMs();
        boolean gated = farm.requireTargetMatch() && !mobs.isEmpty() && !defending;
        if (gated) {
            String seen = snapshot.lastTemplate();
            boolean matched = seen != null && mobs.stream().anyMatch(m -> seen.equals(m.templateName()));
            if (!matched) {
                if (lastSearchZ != null && now - lastSearchZ < asas.searchZMs()) return;
                if (offer("asas-z", queue, steps -> input.tap(KeyCode.Z), now)) lastSearchZ = now;
                return;
            }
            // The match may still be the previous target's nameplate: wait for a frame taken after the Z.
            if (lastSearchZ != null && now - lastSearchZ < TARGET_SETTLE_MS) return;
        }

        SkillSlot skill = nextReady(asas.skills(), now);
        // With the name check on, Z inside a turn would switch to an unchecked mob and R would hit it.
        // In defence Z always comes first: the nearest mob is the one hitting the character.
        boolean z = defending || (asas.zBeforeSkill() && !gated);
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

    /** Notes an HP drop (a mob hitting the character); a rise (potion, regeneration) moves the reference up. */
    private void trackHits(Snapshot snapshot, long now) {
        java.util.OptionalDouble hp = snapshot.bar("hp");
        if (hp.isEmpty()) return;
        double v = hp.getAsDouble();
        if (Double.isNaN(hpRef) || v > hpRef) {
            hpRef = v;
        } else if (hpRef - v >= HIT_DROP) {
            lastHitAt = now;
            hpRef = v;
        }
    }

    /** True while the character is being hit and the defence is on (for the status line and tests). */
    public boolean defending(long now, AsasConfig asas) {
        return asas.defendWhenHit() && lastHitAt != null && now - lastHitAt < asas.defendMs();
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
