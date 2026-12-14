package com.kotomate.modules;

import com.kotomate.core.config.ProfileConfig.FarmConfig;
import com.kotomate.core.config.ProfileConfig.WarriorConfig;
import com.kotomate.input.InputProvider;

import java.util.function.LongConsumer;
import java.util.function.Supplier;

/**
 * Warrior farm / combo: the {@link MeleeComboModule} engine (cooldown priority list, skill bar icon reading, bar key
 * only on change, target search, defence, farm centre) with the warrior turn: (Z,) skill, then R a set number of
 * times (the "2rr" / "3rr" serial combo; R cancels the skill animation), R alone while no skill is ready, and timed
 * buffs re-cast just before they run out.
 */
public final class WarriorComboModule extends MeleeComboModule {
    public WarriorComboModule(InputProvider input, Supplier<FarmConfig> farmSupplier,
                              Supplier<WarriorConfig> warriorSupplier, int priority, LongConsumer pause) {
        super("WarriorComboModule", "warrior", input, farmSupplier, combo(warriorSupplier), style(warriorSupplier),
                priority, pause);
    }

    private static Supplier<com.kotomate.core.config.ProfileConfig.AsasConfig> combo(Supplier<WarriorConfig> w) {
        if (w == null) throw new IllegalArgumentException("warriorSupplier must not be null");
        return () -> {
            WarriorConfig c = w.get();
            return c == null ? null : c.combo();
        };
    }

    private static Supplier<ComboStyle> style(Supplier<WarriorConfig> w) {
        return () -> {
            WarriorConfig c = w.get();
            return c == null ? null : ComboStyle.warrior(c);
        };
    }

    public WarriorComboModule(InputProvider input, Supplier<FarmConfig> farmSupplier,
                              Supplier<WarriorConfig> warriorSupplier) {
        this(input, farmSupplier, warriorSupplier, 10, RepairSwapModule::sleep);
    }
}
