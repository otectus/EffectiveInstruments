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
        ResourceLocation stand = ResourceLocation.fromNamespaceAndPath("evenmoreinstruments", "keyboard_stand");
        ResourceLocation keyboard = ResourceLocation.fromNamespaceAndPath("evenmoreinstruments", "keyboard");
        ResourceLocation koto = ResourceLocation.fromNamespaceAndPath("evenmoreinstruments", "koto");

        assertEquals(keyboard, GenshinNoteBridge.normalizeInstrumentId(stand));
        assertEquals(keyboard, GenshinNoteBridge.normalizeInstrumentId(keyboard));
        assertEquals(koto, GenshinNoteBridge.normalizeInstrumentId(koto));
        assertNull(GenshinNoteBridge.normalizeInstrumentId(null));
    }
}
