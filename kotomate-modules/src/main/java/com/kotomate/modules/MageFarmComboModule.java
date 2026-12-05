package com.kotomate.modules;

import com.kotomate.core.action.Action;
import com.kotomate.core.action.ActionQueue;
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
import java.util.function.Supplier;

/** Mage farm engine: Z target key, priority skill rotation and multi-mob nameplate verification. */
public final class MageFarmComboModule implements AutomationModule {
    private final InputProvider input;
    private final Supplier<FarmConfig> farmConfigSupplier;
    private final Supplier<KeyCode> mainBarSupplier;
    private final int priority;
    private Long lastZMs;
    private Long lastSkillAtMs;
    private final AtomicInteger novaIndex = new AtomicInteger();
    private final Map<String, Long> skillLastAt = new HashMap<>();

    public MageFarmComboModule(InputProvider input, Supplier<ProfileConfig.FarmConfig> farmConfigSupplier,
                               Supplier<KeyCode> mainBarSupplier, int priority) {
        if (input == null) throw new IllegalArgumentException("input must not be null");
        if (farmConfigSupplier == null) throw new IllegalArgumentException("farmConfigSupplier must not be null");
        if (mainBarSupplier == null) throw new IllegalArgumentException("mainBarSupplier must not be null");
        this.input = input;
        this.farmConfigSupplier = farmConfigSupplier;
        this.mainBarSupplier = mainBarSupplier;
        this.priority = priority;
    }

    public MageFarmComboModule(InputProvider input, Supplier<ProfileConfig.FarmConfig> farmConfigSupplier,
                               Supplier<KeyCode> mainBarSupplier) {
        this(input, farmConfigSupplier, mainBarSupplier, 10);
    }

    @Override
    public String name() {
        return "MageFarmComboModule";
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
            KeyCode mainBar = mainBarSupplier.get();
            boolean queued = queue.offer(new Action("farm-skill-" + skill.name(), priority, () -> {
                if (mainBar != null && !skillBar.equals(mainBar)) input.tap(skillBar);
                input.tap(slotKey);
                if (skill.areaSkill() && !cfg.novaPoints().isEmpty()) {
                    Point2D pt = cfg.novaPoints().get(
                            Math.floorMod(novaIndex.getAndIncrement(), cfg.novaPoints().size()));
                    input.leftClick(pt.x(), pt.y());
                    if (cfg.novaSwCancel()) {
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
