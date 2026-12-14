package com.kotomate.modules;

import com.kotomate.core.config.ProfileConfig.ArcherConfig;
import com.kotomate.core.config.ProfileConfig.AsasConfig;
import com.kotomate.core.config.ProfileConfig.FarmConfig;
import com.kotomate.input.InputProvider;

import java.util.function.LongConsumer;
import java.util.function.Supplier;

/**
 * Archer ("Okçu") farm / combo: the {@link MeleeComboModule} engine (cooldown priority list, skill bar icons per
 * page, bar key only on change, target search, defence, farm centre, buffs) with the archer turn: (Z,) skill, then
 * W and S held equally long to cut the cast animation while the arrow flies, next turn "Atak hızı" after the skill.
 */
public final class ArcherComboModule extends MeleeComboModule {
    public ArcherComboModule(InputProvider input, Supplier<FarmConfig> farmSupplier,
                             Supplier<ArcherConfig> archerSupplier, int priority, LongConsumer pause) {
        super("ArcherComboModule", "archer", input, farmSupplier, combo(archerSupplier), style(archerSupplier),
                priority, pause);
    }

    public ArcherComboModule(InputProvider input, Supplier<FarmConfig> farmSupplier,
                             Supplier<ArcherConfig> archerSupplier) {
        this(input, farmSupplier, archerSupplier, 10, RepairSwapModule::sleep);
    }

    private static Supplier<AsasConfig> combo(Supplier<ArcherConfig> a) {
        if (a == null) throw new IllegalArgumentException("archerSupplier must not be null");
        return () -> {
            ArcherConfig c = a.get();
            return c == null ? null : c.combo();
        };
    }

    private static Supplier<ComboStyle> style(Supplier<ArcherConfig> a) {
        return () -> {
            ArcherConfig c = a.get();
            return c == null ? null : ComboStyle.archer(c);
        };
    }
}
