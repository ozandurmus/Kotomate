package com.kotomate.app;

import com.kotomate.input.KeyCode;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class HotkeyParseTest {

    @Test
    void readsAltDigitsAndPlainKeys() {
        assertEquals(new AppContext.Hotkey(true, KeyCode.DIGIT_1), AppContext.Hotkey.parse("Alt+1"));
        assertEquals(new AppContext.Hotkey(true, KeyCode.DIGIT_9), AppContext.Hotkey.parse(" ALT + DIGIT_9 "));
        assertEquals(new AppContext.Hotkey(false, KeyCode.F5), AppContext.Hotkey.parse("f5"));
        assertEquals("Alt+3", new AppContext.Hotkey(true, KeyCode.DIGIT_3).toString());
    }

    @Test
    void emptyOrUnknownIsNull() {
        assertNull(AppContext.Hotkey.parse(""));
        assertNull(AppContext.Hotkey.parse("Alt+Ğ"));
    }
}
