package com.kotomate.app;

import com.kotomate.core.config.ProfileConfig.SafetyConfig;

import java.util.function.LongSupplier;
import java.util.function.Supplier;

/** Test access to the package-private notifier constructor (fake transport and clock, synchronous sends). */
public final class NotifierTestAccess {
    private NotifierTestAccess() {
    }

    public static Notifier create(Supplier<SafetyConfig> config, Notifier.Transport transport, LongSupplier clock) {
        return new Notifier(config, transport, clock, false);
    }
}
