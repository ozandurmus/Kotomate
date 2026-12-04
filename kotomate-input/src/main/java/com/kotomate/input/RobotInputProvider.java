package com.kotomate.input;

import java.awt.Robot;

public final class RobotInputProvider implements InputProvider {
    private final Robot robot;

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
        robot.keyPress(key.awtKey());
    }

    @Override
    public void releaseKey(KeyCode key) {
        if (key == null) throw new IllegalArgumentException("key must not be null");
        robot.keyRelease(key.awtKey());
    }
}
