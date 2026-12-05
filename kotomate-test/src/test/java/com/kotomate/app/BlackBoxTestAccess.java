package com.kotomate.app;

import java.nio.file.Path;
import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;

/** Test access to the package-private black-box constructor (synchronous dumps, fake clock). */
public final class BlackBoxTestAccess {
    private BlackBoxTestAccess() {
    }

    public static BlackBoxRecorder create(Path dir, BooleanSupplier enabled, LongSupplier clock) {
        return new BlackBoxRecorder(dir, enabled, clock, false);
    }

    public static String slug(String reason) {
        return BlackBoxRecorder.slug(reason);
    }
}
