package com.kotomate.input;

public interface InputProvider {
    void pressKey(KeyCode key);

    void releaseKey(KeyCode key);

    default void releaseAll() {
    }

    default void tap(KeyCode key) {
        pressKey(key);
        releaseKey(key);
    }

    default void moveMouse(int x, int y) {
    }

    default void pressLeftMouse() {
    }

    default void releaseLeftMouse() {
    }

    default void leftClick(int x, int y) {
        moveMouse(x, y);
        pressLeftMouse();
        releaseLeftMouse();
    }

    default void pressRightMouse() {
    }

    default void releaseRightMouse() {
    }

    default void rightClick(int x, int y) {
        moveMouse(x, y);
        pressRightMouse();
        releaseRightMouse();
    }
}
