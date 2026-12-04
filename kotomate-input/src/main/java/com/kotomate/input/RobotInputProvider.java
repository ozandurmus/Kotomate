package com.kotomate.input;

import java.awt.Robot;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

public final class RobotInputProvider implements InputProvider {
    private final Robot robot;
    private final Set<KeyCode> held = Collections.synchronizedSet(EnumSet.noneOf(KeyCode.class));

    public RobotInputProvider() {
        this(createDefaultRobot());
    }

    private static Robot createDefaultRobot() {
        try {
            return new Robot();
        } catch (java.awt.AWTException e) {
            throw new IllegalStateException("robot oluşturulamadı", e);
        }
    }

    public RobotInputProvider(Robot robot) {
        if (robot == null) throw new IllegalArgumentException("robot must not be null");
        this.robot = robot;
    }

    @Override
    public void pressKey(KeyCode key) {
        if (key == null) throw new IllegalArgumentException("key must not be null");
        held.add(key);
        robot.keyPress(key.awtKey());
    }

    @Override
    public void releaseKey(KeyCode key) {
        if (key == null) throw new IllegalArgumentException("key must not be null");
        robot.keyRelease(key.awtKey());
        held.remove(key);
    }

    @Override
    public void releaseAll() {
        List<KeyCode> snapshot;
        synchronized (held) {
            snapshot = new ArrayList<>(held);
        }
        for (KeyCode key : snapshot) {
            try {
                robot.keyRelease(key.awtKey());
            } finally {
                held.remove(key);
            }
        }
    }
}
