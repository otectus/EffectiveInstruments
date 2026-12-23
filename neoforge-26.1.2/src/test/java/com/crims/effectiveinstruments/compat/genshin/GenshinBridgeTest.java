package com.crims.effectiveinstruments.compat.genshin;

import net.minecraft.resources.Identifier;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * Regression checks for {@link GenshinNoteBridge#normalizeInstrumentId(Identifier)}.
 */
class GenshinBridgeTest {

    @Test
    void normalizesKeyboardStandBlockIdToKeyboard() {
        Identifier stand = Identifier.fromNamespaceAndPath("evenmoreinstruments", "keyboard_stand");
        Identifier keyboard = Identifier.fromNamespaceAndPath("evenmoreinstruments", "keyboard");
        Identifier koto = Identifier.fromNamespaceAndPath("evenmoreinstruments", "koto");

        assertEquals(keyboard, GenshinNoteBridge.normalizeInstrumentId(stand));
        assertEquals(keyboard, GenshinNoteBridge.normalizeInstrumentId(keyboard));
        assertEquals(koto, GenshinNoteBridge.normalizeInstrumentId(koto));
        assertNull(GenshinNoteBridge.normalizeInstrumentId(null));
    }
}
