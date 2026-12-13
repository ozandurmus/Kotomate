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

    /**
     * Types {@code text} key by key through {@link #tap(KeyCode)}, so a humanized provider spaces the keys and a
     * dry run only records them. Letters, digits and spaces only; capitals are typed with Shift held. The whole text
     * is checked first: an unsupported character throws before any key is sent.
     */
    default void typeText(String text) {
        if (text == null) throw new IllegalArgumentException("text must not be null");
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (KeyCode.forChar(c).isEmpty()) {
                throw new IllegalArgumentException("cannot type '" + c + "' at " + i);
            }
        }
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            KeyCode key = KeyCode.forChar(c).orElseThrow();
            if (Character.isUpperCase(c)) {
                pressKey(KeyCode.SHIFT);
                try {
                    tap(key);
                } finally {
                    releaseKey(KeyCode.SHIFT);
                }
            } else {
                tap(key);
            }
        }
    }

    /** Sends one chat line: Enter opens the chat box, the text is typed, Enter sends it. */
    default void sendChatLine(String text) {
        if (text == null) throw new IllegalArgumentException("text must not be null");
        for (int i = 0; i < text.length(); i++) {
            if (KeyCode.forChar(text.charAt(i)).isEmpty()) {
                throw new IllegalArgumentException("cannot type '" + text.charAt(i) + "' at " + i);
            }
        }
        tap(KeyCode.ENTER);
        typeText(text);
        tap(KeyCode.ENTER);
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
