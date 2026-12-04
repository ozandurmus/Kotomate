package com.kotomate.core.logging;

import java.util.logging.Level;
import java.util.logging.Logger;

public final class Log {
    private Log() {
    }

    public static Logger get(Class<?> owner) {
        return Logger.getLogger(owner.getName());
    }

    public static Logger get(String name) {
        return Logger.getLogger(name);
    }

    public static void info(Class<?> owner, String message) {
        get(owner).log(Level.INFO, message);
    }

    public static void warn(Class<?> owner, String message) {
        get(owner).log(Level.WARNING, message);
    }

    public static void error(Class<?> owner, String message, Throwable error) {
        get(owner).log(Level.SEVERE, message, error);
    }
}
