package com.crims.effectiveinstruments.compat.genshin;

import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * Regression checks for {@link GenshinNoteBridge#normalizeInstrumentId(ResourceLocation)}.
 */
class GenshinBridgeTest {

    @Test
    void normalizesKeyboardStandBlockIdToKeyboard() {
        ResourceLocation stand = new ResourceLocation("evenmoreinstruments", "keyboard_stand");
        ResourceLocation keyboard = new ResourceLocation("evenmoreinstruments", "keyboard");
        ResourceLocation koto = new ResourceLocation("evenmoreinstruments", "koto");

        assertEquals(keyboard, GenshinNoteBridge.normalizeInstrumentId(stand));
        assertEquals(keyboard, GenshinNoteBridge.normalizeInstrumentId(keyboard));
        assertEquals(koto, GenshinNoteBridge.normalizeInstrumentId(koto));
        assertNull(GenshinNoteBridge.normalizeInstrumentId(null));
    }
}
