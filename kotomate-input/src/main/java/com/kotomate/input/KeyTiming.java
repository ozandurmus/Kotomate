package com.kotomate.input;

import java.time.Duration;
import java.util.random.RandomGenerator;

public record KeyTiming(Duration holdMin, Duration holdMax) {
    public static final KeyTiming DEFAULT = new KeyTiming(Duration.ofMillis(40), Duration.ofMillis(90));

    public KeyTiming {
        if (holdMin == null || holdMax == null) throw new IllegalArgumentException("durations must not be null");
        if (holdMin.isZero() || holdMin.isNegative()) throw new IllegalArgumentException("holdMin must be > 0");
        if (holdMin.compareTo(holdMax) > 0) throw new IllegalArgumentException("holdMin must be <= holdMax");
    }

    public long sampleHoldMs(RandomGenerator rng) {
        long min = holdMin.toMillis();
        long max = holdMax.toMillis();
        if (min == max) return min;
        return rng.nextLong(min, max + 1);
    }
}
