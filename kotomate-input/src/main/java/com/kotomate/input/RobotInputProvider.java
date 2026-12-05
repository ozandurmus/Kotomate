package com.kotomate.input;

import java.awt.Robot;
import java.awt.event.InputEvent;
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
    public void moveMouse(int x, int y) {
        robot.mouseMove(x, y);
    }

    @Override
    public void pressLeftMouse() {
        robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
    }

    @Override
    public void releaseLeftMouse() {
        robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
    }

    @Override
    public void leftClick(int x, int y) {
        robot.mouseMove(x, y);
        robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
        robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
    }

    @Override
    public void pressRightMouse() {
        robot.mousePress(InputEvent.BUTTON3_DOWN_MASK);
    }

    @Override
    public void releaseRightMouse() {
        robot.mouseRelease(InputEvent.BUTTON3_DOWN_MASK);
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
        // A stop in the middle of a click must not leave a mouse button down either.
        robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
        robot.mouseRelease(InputEvent.BUTTON3_DOWN_MASK);
    }
}
