package com.crims.effectiveinstruments.compat.immersivemelodies;

import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Regression checks for {@link ImmersiveMelodiesCompat#isPlayingStackComponents(Object, Object)}.
 * Immersive Melodies' {@code InstrumentItem.deselect()} deletes {@code "melody"}
 * without clearing {@code "playing"}, so {@code isPlayingStackComponents} must require a
 * non-null/non-empty {@code "melody"} alongside {@code playing != false}.
 */
class ImmersiveMelodiesStateTest {

    @Test
    void nullMelodyIsNotPlaying() {
        assertFalse(ImmersiveMelodiesCompat.isPlayingStackComponents(null, null));
        assertFalse(ImmersiveMelodiesCompat.isPlayingStackComponents(null, Boolean.FALSE));
    }

    @Test
    void melodyWithTrueOrMissingPlayingFlagIsPlaying() {
        ResourceLocation melody = ResourceLocation.fromNamespaceAndPath("immersive_melodies", "song.mid");
        assertTrue(ImmersiveMelodiesCompat.isPlayingStackComponents(melody, Boolean.TRUE));
        assertTrue(ImmersiveMelodiesCompat.isPlayingStackComponents(melody, null));
    }

    @Test
    void pausedMelodyIsNotPlaying() {
        ResourceLocation melody = ResourceLocation.fromNamespaceAndPath("immersive_melodies", "song.mid");
        assertFalse(ImmersiveMelodiesCompat.isPlayingStackComponents(melody, Boolean.FALSE));
    }

    @Test
    void deselectedOrEmptyMelodyWithStalePlayingFlagIsNotPlaying() {
        assertFalse(ImmersiveMelodiesCompat.isPlayingStackComponents(null, Boolean.TRUE));
        assertFalse(ImmersiveMelodiesCompat.isPlayingStackComponents("", Boolean.TRUE));
    }
}
