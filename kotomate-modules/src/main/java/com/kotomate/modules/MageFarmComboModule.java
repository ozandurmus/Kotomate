package com.kotomate.modules;

import com.kotomate.core.action.Action;
import com.kotomate.core.action.ActionQueue;
import com.kotomate.core.action.ActionSteps;
import com.kotomate.core.config.ProfileConfig;
import com.kotomate.core.config.ProfileConfig.FarmConfig;
import com.kotomate.core.config.ProfileConfig.MobTarget;
import com.kotomate.core.config.ProfileConfig.Point2D;
import com.kotomate.core.config.ProfileConfig.SkillSlot;
import com.kotomate.core.snapshot.Snapshot;
import com.kotomate.input.InputProvider;
import com.kotomate.input.KeyCode;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.LongConsumer;
import java.util.function.Supplier;

/** Mage farm engine: Z target key, priority skill rotation and multi-mob nameplate verification. */
public final class MageFarmComboModule implements AutomationModule {
    private final InputProvider input;
    private final Supplier<FarmConfig> farmConfigSupplier;
    private final Supplier<KeyCode> mainBarSupplier;
    private final int priority;
    private final LongConsumer pause;
    /** Wait after the area skill key before clicking the target point (cast start). */
    static final long NOVA_CAST_WAIT_MS = 150;
    /** Wait after the click before the S/W cancel, so the cast is not interrupted. */
    static final long NOVA_CLICK_WAIT_MS = 600;
    private Long lastZMs;
    private Long lastSkillAtMs;
    private final AtomicInteger novaIndex = new AtomicInteger();
    private final Map<String, Long> skillLastAt = new HashMap<>();

    public MageFarmComboModule(InputProvider input, Supplier<ProfileConfig.FarmConfig> farmConfigSupplier,
                               Supplier<KeyCode> mainBarSupplier, int priority) {
        this(input, farmConfigSupplier, mainBarSupplier, priority, RepairSwapModule::sleep);
    }

    public MageFarmComboModule(InputProvider input, Supplier<ProfileConfig.FarmConfig> farmConfigSupplier,
                               Supplier<KeyCode> mainBarSupplier, int priority, LongConsumer pause) {
        if (input == null) throw new IllegalArgumentException("input must not be null");
        if (farmConfigSupplier == null) throw new IllegalArgumentException("farmConfigSupplier must not be null");
        if (mainBarSupplier == null) throw new IllegalArgumentException("mainBarSupplier must not be null");
        this.input = input;
        this.farmConfigSupplier = farmConfigSupplier;
        this.mainBarSupplier = mainBarSupplier;
        this.priority = priority;
        this.pause = pause != null ? pause : RepairSwapModule::sleep;
    }

    public MageFarmComboModule(InputProvider input, Supplier<ProfileConfig.FarmConfig> farmConfigSupplier,
                               Supplier<KeyCode> mainBarSupplier) {
        this(input, farmConfigSupplier, mainBarSupplier, 10);
    }

    @Override
    public String name() {
        return "MageFarmComboModule";
    }

    private volatile java.util.function.IntSupplier novaJitter = () -> 0;

    /** Random offset (0..px in each direction) added to every nova click so the clicks never repeat exactly. */
    public void setNovaJitter(java.util.function.IntSupplier px) {
        novaJitter = px != null ? px : () -> 0;
    }

    static int jitter(int px) {
        return px <= 0 ? 0 : java.util.concurrent.ThreadLocalRandom.current().nextInt(-px, px + 1);
    }

    @Override
    public void evaluate(Snapshot snapshot, ActionQueue queue) {
        if (snapshot == null) throw new IllegalArgumentException("snapshot must not be null");
        if (queue == null) throw new IllegalArgumentException("queue must not be null");
        FarmConfig cfg = farmConfigSupplier.get();
        if (cfg == null || !cfg.enabled()) return;
        long now = snapshot.timestampMs();

        if (cfg.zEnabled() && (lastZMs == null || now - lastZMs >= cfg.zSpeedMs())) {
            lastZMs = now;
            queue.offer(new Action("farm-z", priority + 1, () -> input.tap(KeyCode.Z)));
        }

        List<MobTarget> enabledMobs = cfg.mobs().stream().filter(MobTarget::enabled).toList();
        if (cfg.requireTargetMatch() && !enabledMobs.isEmpty()) {
            String seen = snapshot.lastTemplate();
            boolean matched = seen != null && enabledMobs.stream().anyMatch(m -> seen.equals(m.templateName()));
            if (!matched) return;
        }

        if (lastSkillAtMs != null && now - lastSkillAtMs < cfg.skillSpeedMs()) return;
        for (SkillSlot skill : cfg.skills()) {
            if (!skill.enabled()) continue;
            String skillId = skill.name() + "|" + skill.barKey() + "|" + skill.slotKey();
            Long last = skillLastAt.get(skillId);
            if (last != null && now - last < skill.cooldownMs()) continue;
            KeyCode skillBar = KeyCode.valueOf(skill.barKey());
            KeyCode slotKey = KeyCode.valueOf(skill.slotKey());
            boolean queued = queue.offer(new Action("farm-skill-" + skill.name(), priority, () -> {
                // Always select the skill's bar: a pot or repair may have left another bar active.
                input.tap(skillBar);
                ActionSteps.abortIfInterrupted();
                input.tap(slotKey);
                if (skill.areaSkill() && !cfg.novaPoints().isEmpty()) {
                    Point2D pt = cfg.novaPoints().get(
                            Math.floorMod(novaIndex.getAndIncrement(), cfg.novaPoints().size()));
                    // F12 / crit between steps: stop here instead of sending the click and S/W anyway.
                    pause.accept(NOVA_CAST_WAIT_MS);
                    ActionSteps.abortIfInterrupted();
                    int j = Math.max(0, novaJitter.getAsInt());
                    input.leftClick(pt.x() + jitter(j), pt.y() + jitter(j));
                    if (cfg.novaSwCancel()) {
                        pause.accept(NOVA_CLICK_WAIT_MS);
                        ActionSteps.abortIfInterrupted();
                        input.tap(KeyCode.S);
                        input.tap(KeyCode.W);
                    }
                }
            }));
            // Start cooldowns only when the action was really queued, so a full queue does not eat the skill.
            if (queued) {
                lastSkillAtMs = now;
                skillLastAt.put(skillId, now);
            }
            break;
        }
    }
}
