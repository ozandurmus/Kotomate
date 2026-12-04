package com.kotomate.test;

import com.kotomate.core.config.ModuleConfig;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ModuleConfigTest {
    @Test
    void parsesBarAndModuleLines() {
        String text = """
                # comment

                bar hp 10 20 100 8 color=red
                module potion potion1 key=F1 low=0.4 priority=30
                module magefarm key=F2
                """;
        ModuleConfig.ModulesConfig cfg = ModuleConfig.parseText(text);
        assertEquals(1, cfg.bars().size());
        ModuleConfig.BarDef bar = cfg.bars().get(0);
        assertEquals("hp", bar.name());
        assertEquals(10, bar.x());
        assertEquals(20, bar.y());
        assertEquals(100, bar.width());
        assertEquals(8, bar.height());
        assertEquals("red", bar.params().get("color"));

        assertEquals(2, cfg.modules().size());
        ModuleConfig.ModuleDef potion = cfg.modules().get(0);
        assertEquals("potion", potion.type());
        assertEquals("potion1", potion.name());
        assertEquals(30, potion.priority());
        assertEquals("F1", potion.params().get("key"));
        assertEquals("0.4", potion.params().get("low"));

        ModuleConfig.ModuleDef farm = cfg.modules().get(1);
        assertEquals("magefarm_module", farm.name());
        assertEquals(10, farm.priority());
        assertEquals("F2", farm.params().get("key"));
    }

    @Test
    void skipsMalformedLinesWithoutThrowing() {
        String text = """
                bar hp notanumber 2 3 4
                bar short 1 2
                module potion x priority=abc
                unknown line here
                module potion ok key=F1
                """;
        ModuleConfig.ModulesConfig cfg = assertDoesNotThrow(() -> ModuleConfig.parseText(text));
        assertTrue(cfg.bars().isEmpty());
        assertEquals(1, cfg.modules().size());
        assertEquals("ok", cfg.modules().get(0).name());
    }

    @Test
    void nullAndEmptyTextYieldEmptyConfig() {
        assertTrue(ModuleConfig.parseText(null).modules().isEmpty());
        assertTrue(ModuleConfig.parseText("").bars().isEmpty());
    }
}
