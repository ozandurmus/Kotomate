package com.kotomate.input;

import com.github.kwhat.jnativehook.keyboard.NativeKeyEvent;

import java.awt.event.KeyEvent;

public enum KeyCode {
    ENTER(KeyEvent.VK_ENTER, NativeKeyEvent.VC_ENTER),
    SPACE(KeyEvent.VK_SPACE, NativeKeyEvent.VC_SPACE),
    TAB(KeyEvent.VK_TAB, NativeKeyEvent.VC_TAB),
    ESCAPE(KeyEvent.VK_ESCAPE, NativeKeyEvent.VC_ESCAPE),
    BACK_SPACE(KeyEvent.VK_BACK_SPACE, NativeKeyEvent.VC_BACKSPACE),
    DELETE(KeyEvent.VK_DELETE, NativeKeyEvent.VC_DELETE),
    HOME(KeyEvent.VK_HOME, NativeKeyEvent.VC_HOME),
    END(KeyEvent.VK_END, NativeKeyEvent.VC_END),
    PAGE_UP(KeyEvent.VK_PAGE_UP, NativeKeyEvent.VC_PAGE_UP),
    PAGE_DOWN(KeyEvent.VK_PAGE_DOWN, NativeKeyEvent.VC_PAGE_DOWN),
    ARROW_UP(KeyEvent.VK_UP, NativeKeyEvent.VC_UP),
    ARROW_DOWN(KeyEvent.VK_DOWN, NativeKeyEvent.VC_DOWN),
    ARROW_LEFT(KeyEvent.VK_LEFT, NativeKeyEvent.VC_LEFT),
    ARROW_RIGHT(KeyEvent.VK_RIGHT, NativeKeyEvent.VC_RIGHT),
    F1(KeyEvent.VK_F1, NativeKeyEvent.VC_F1),
    F2(KeyEvent.VK_F2, NativeKeyEvent.VC_F2),
    F3(KeyEvent.VK_F3, NativeKeyEvent.VC_F3),
    F4(KeyEvent.VK_F4, NativeKeyEvent.VC_F4),
    F5(KeyEvent.VK_F5, NativeKeyEvent.VC_F5),
    F6(KeyEvent.VK_F6, NativeKeyEvent.VC_F6),
    F7(KeyEvent.VK_F7, NativeKeyEvent.VC_F7),
    F8(KeyEvent.VK_F8, NativeKeyEvent.VC_F8),
    F9(KeyEvent.VK_F9, NativeKeyEvent.VC_F9),
    F10(KeyEvent.VK_F10, NativeKeyEvent.VC_F10),
    F11(KeyEvent.VK_F11, NativeKeyEvent.VC_F11),
    F12(KeyEvent.VK_F12, NativeKeyEvent.VC_F12),
    SHIFT(KeyEvent.VK_SHIFT, NativeKeyEvent.VC_SHIFT),
    CONTROL(KeyEvent.VK_CONTROL, NativeKeyEvent.VC_CONTROL),
    ALT(KeyEvent.VK_ALT, NativeKeyEvent.VC_ALT),
    META(KeyEvent.VK_META, NativeKeyEvent.VC_META),
    A(KeyEvent.VK_A, NativeKeyEvent.VC_A),
    B(KeyEvent.VK_B, NativeKeyEvent.VC_B),
    C(KeyEvent.VK_C, NativeKeyEvent.VC_C),
    D(KeyEvent.VK_D, NativeKeyEvent.VC_D),
    E(KeyEvent.VK_E, NativeKeyEvent.VC_E),
    F(KeyEvent.VK_F, NativeKeyEvent.VC_F),
    G(KeyEvent.VK_G, NativeKeyEvent.VC_G),
    H(KeyEvent.VK_H, NativeKeyEvent.VC_H),
    I(KeyEvent.VK_I, NativeKeyEvent.VC_I),
    J(KeyEvent.VK_J, NativeKeyEvent.VC_J),
    K(KeyEvent.VK_K, NativeKeyEvent.VC_K),
    L(KeyEvent.VK_L, NativeKeyEvent.VC_L),
    M(KeyEvent.VK_M, NativeKeyEvent.VC_M),
    N(KeyEvent.VK_N, NativeKeyEvent.VC_N),
    O(KeyEvent.VK_O, NativeKeyEvent.VC_O),
    P(KeyEvent.VK_P, NativeKeyEvent.VC_P),
    Q(KeyEvent.VK_Q, NativeKeyEvent.VC_Q),
    R(KeyEvent.VK_R, NativeKeyEvent.VC_R),
    S(KeyEvent.VK_S, NativeKeyEvent.VC_S),
    T(KeyEvent.VK_T, NativeKeyEvent.VC_T),
    U(KeyEvent.VK_U, NativeKeyEvent.VC_U),
    V(KeyEvent.VK_V, NativeKeyEvent.VC_V),
    W(KeyEvent.VK_W, NativeKeyEvent.VC_W),
    X(KeyEvent.VK_X, NativeKeyEvent.VC_X),
    Y(KeyEvent.VK_Y, NativeKeyEvent.VC_Y),
    Z(KeyEvent.VK_Z, NativeKeyEvent.VC_Z),
    DIGIT_0(KeyEvent.VK_0, NativeKeyEvent.VC_0),
    DIGIT_1(KeyEvent.VK_1, NativeKeyEvent.VC_1),
    DIGIT_2(KeyEvent.VK_2, NativeKeyEvent.VC_2),
    DIGIT_3(KeyEvent.VK_3, NativeKeyEvent.VC_3),
    DIGIT_4(KeyEvent.VK_4, NativeKeyEvent.VC_4),
    DIGIT_5(KeyEvent.VK_5, NativeKeyEvent.VC_5),
    DIGIT_6(KeyEvent.VK_6, NativeKeyEvent.VC_6),
    DIGIT_7(KeyEvent.VK_7, NativeKeyEvent.VC_7),
    DIGIT_8(KeyEvent.VK_8, NativeKeyEvent.VC_8),
    DIGIT_9(KeyEvent.VK_9, NativeKeyEvent.VC_9);

    private final int awtKey;
    private final int nativeKey;

    KeyCode(int awtKey, int nativeKey) {
        this.awtKey = awtKey;
        this.nativeKey = nativeKey;
    }

    /**
     * The key that types {@code c}: ASCII letters (either case; the caller adds Shift for capitals), digits and
     * space. Empty for anything else.
     */
    public static java.util.Optional<KeyCode> forChar(char c) {
        if (c == ' ') return java.util.Optional.of(SPACE);
        if (c >= '0' && c <= '9') return java.util.Optional.of(valueOf("DIGIT_" + c));
        char u = Character.toUpperCase(c);
        if (u >= 'A' && u <= 'Z') return java.util.Optional.of(valueOf(String.valueOf(u)));
        return java.util.Optional.empty();
    }

    public int awtKey() {
        return awtKey;
    }

    public int nativeKey() {
        return nativeKey;
    }
}
