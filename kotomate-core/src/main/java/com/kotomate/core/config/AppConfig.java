package com.kotomate.core.config;

import java.io.IOException;
import java.io.InputStream;
import java.util.Properties;

public final class AppConfig {
    private static final String RESOURCE = "config.properties";
    private static final int DEFAULT_POLL_INTERVAL_MS = 100;
    private static final int DEFAULT_ACTION_QUEUE_MAX_SIZE = 50;

    private final int pollIntervalMs;
    private final int actionQueueMaxSize;

    public AppConfig(int pollIntervalMs, int actionQueueMaxSize) {
        if (pollIntervalMs <= 0) throw new IllegalArgumentException("pollIntervalMs must be > 0");
        if (actionQueueMaxSize <= 0) throw new IllegalArgumentException("actionQueueMaxSize must be > 0");
        this.pollIntervalMs = pollIntervalMs;
        this.actionQueueMaxSize = actionQueueMaxSize;
    }

    public static AppConfig load() throws IOException {
        return load(Thread.currentThread().getContextClassLoader());
    }

    public static AppConfig load(ClassLoader classLoader) throws IOException {
        Properties properties = new Properties();
        try (InputStream in = classLoader.getResourceAsStream(RESOURCE)) {
            if (in == null) {
                return new AppConfig(DEFAULT_POLL_INTERVAL_MS, DEFAULT_ACTION_QUEUE_MAX_SIZE);
            }
            properties.load(in);
        }
        int pollIntervalMs = parseInt(properties.getProperty("poll.interval.ms"), DEFAULT_POLL_INTERVAL_MS);
        int actionQueueMaxSize = parseInt(properties.getProperty("action.queue.max.size"), DEFAULT_ACTION_QUEUE_MAX_SIZE);
        return new AppConfig(pollIntervalMs, actionQueueMaxSize);
    }

    private static int parseInt(String value, int fallback) {
        if (value == null || value.isBlank()) return fallback;
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    public int pollIntervalMs() {
        return pollIntervalMs;
    }

    public int actionQueueMaxSize() {
        return actionQueueMaxSize;
    }
}
