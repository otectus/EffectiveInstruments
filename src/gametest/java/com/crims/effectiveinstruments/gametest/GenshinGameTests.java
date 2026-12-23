package com.crims.effectiveinstruments.gametest;

import net.minecraft.gametest.framework.TestFunction;
import net.minecraftforge.fml.ModList;

import java.util.List;

/**
 * Dispatcher for Genshin Instruments GameTests. Never imports GI or Architectury types directly,
 * selecting between GI 5.2 Architectury events and legacy GI 5.0 Forge EventBus tests before loading.
 */
final class GenshinGameTests {

    static List<TestFunction> tests() {
        if (!ModList.get().isLoaded("genshinstrument")) return List.of();
        boolean legacy = Boolean.getBoolean("effectiveinstruments.gametest.expectGenshinLegacy");
        return legacy ? Genshin50LegacyGameTests.tests() : Genshin52GameTests.tests();
    }

    private GenshinGameTests() {}
}
