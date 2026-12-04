package com.kotomate.input;

@FunctionalInterface
public interface Sleeper {
    void sleep(long ms) throws InterruptedException;
}
