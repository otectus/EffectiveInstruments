package com.crims.effectiveinstruments.aura;

import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Regression checks for placed-block ID matching in {@link AuraManager}.
 */
class PlacedBlockMatchingTest {

    private static final ResourceLocation EMI_KOTO = ResourceLocation.fromNamespaceAndPath("evenmoreinstruments", "koto");
    private static final ResourceLocation EMI_KEYBOARD = ResourceLocation.fromNamespaceAndPath("evenmoreinstruments", "keyboard");
    private static final ResourceLocation EMI_KEYBOARD_STAND = ResourceLocation.fromNamespaceAndPath("evenmoreinstruments", "keyboard_stand");
    private static final ResourceLocation CHEST = ResourceLocation.fromNamespaceAndPath("minecraft", "chest");

    @Test
    void exactAndKeyboardStandMatchesWork() {
        assertTrue(AuraManager.isMatchingPlacedBlock(EMI_KOTO, EMI_KOTO));
        assertTrue(AuraManager.isMatchingPlacedBlock(EMI_KEYBOARD, EMI_KEYBOARD));
        assertTrue(AuraManager.isMatchingPlacedBlock(EMI_KEYBOARD, EMI_KEYBOARD_STAND));
    }

    @Test
    void reverseMismatchedAndNullIdsAreRejected() {
        assertFalse(AuraManager.isMatchingPlacedBlock(EMI_KEYBOARD_STAND, EMI_KEYBOARD));
        assertFalse(AuraManager.isMatchingPlacedBlock(EMI_KOTO, CHEST));
        assertFalse(AuraManager.isMatchingPlacedBlock(EMI_KOTO, EMI_KEYBOARD));
        assertFalse(AuraManager.isMatchingPlacedBlock(null, EMI_KOTO));
        assertFalse(AuraManager.isMatchingPlacedBlock(EMI_KOTO, null));
    }
}
