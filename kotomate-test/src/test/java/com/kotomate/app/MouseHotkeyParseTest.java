package com.kotomate.app;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class MouseHotkeyParseTest {

    @Test
    void mouseSideButtonsAreHotkeys() {
        assertEquals(4, AppContext.Hotkey.parse("X1").mouse());
        assertEquals(4, AppContext.Hotkey.parse("mouse x1").mouse());
        assertEquals(5, AppContext.Hotkey.parse("X2").mouse());
        assertEquals(5, AppContext.Hotkey.parse("Mouse5").mouse());
        assertNull(AppContext.Hotkey.parse("X1").key());
        assertEquals("X1", AppContext.Hotkey.parse("x1").toString());
        assertEquals("X2", AppContext.Hotkey.parse("x2").toString());
        assertEquals(0, AppContext.Hotkey.parse("F9").mouse());
    }
}
