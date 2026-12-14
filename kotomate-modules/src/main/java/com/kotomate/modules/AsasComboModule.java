package com.kotomate.modules;

import com.kotomate.core.config.ProfileConfig.AsasConfig;
import com.kotomate.core.config.ProfileConfig.BuffConfig;
import com.kotomate.core.config.ProfileConfig.FarmConfig;
import com.kotomate.input.InputProvider;

import java.util.function.LongConsumer;
import java.util.function.Supplier;

/** Assassin farm: the {@link MeleeComboModule} engine with the assassin turn (Z, R, skill, R) and its buffs. */
public final class AsasComboModule extends MeleeComboModule {
    public AsasComboModule(InputProvider input, Supplier<FarmConfig> farmSupplier, Supplier<AsasConfig> asasSupplier,
                           int priority, LongConsumer pause) {
        super("AsasComboModule", "asas", input, farmSupplier, asasSupplier, null, priority, pause);
    }

    /** With the assassin's buffs (Wolf ...): pressed when their icon is missing, or on their re-cast interval. */
    public AsasComboModule(InputProvider input, Supplier<FarmConfig> farmSupplier, Supplier<AsasConfig> asasSupplier,
                           Supplier<BuffConfig> buffs, int priority, LongConsumer pause) {
        super("AsasComboModule", "asas", input, farmSupplier, asasSupplier, style(asasSupplier, buffs), priority,
                pause);
    }

    public AsasComboModule(InputProvider input, Supplier<FarmConfig> farmSupplier, Supplier<AsasConfig> asasSupplier,
                           Supplier<BuffConfig> buffs) {
        this(input, farmSupplier, asasSupplier, buffs, 10, RepairSwapModule::sleep);
    }

    private static Supplier<ComboStyle> style(Supplier<AsasConfig> asas, Supplier<BuffConfig> buffs) {
        if (buffs == null) return null;
        return () -> {
            AsasConfig a = asas.get();
            return a == null ? null : ComboStyle.assassin(a, buffs.get());
        };
    }

    public AsasComboModule(InputProvider input, Supplier<FarmConfig> farmSupplier, Supplier<AsasConfig> asasSupplier) {
        this(input, farmSupplier, asasSupplier, 10, RepairSwapModule::sleep);
    }
}
