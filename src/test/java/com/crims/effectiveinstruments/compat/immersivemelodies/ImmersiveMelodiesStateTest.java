package com.crims.effectiveinstruments.compat.immersivemelodies;

import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Regression checks for {@link ImmersiveMelodiesCompat#isPlayingStackNbt(CompoundTag)}.
 * Immersive Melodies' {@code InstrumentItem.deselect()} deletes {@code "melody"}
 * without clearing {@code "playing"}, so {@code isPlayingStackNbt} must require a
 * non-empty {@code "melody"} alongside {@code playing != false}.
 */
class ImmersiveMelodiesStateTest {

    @Test
    void nullAndEmptyTagsAreNotPlaying() {
        assertFalse(ImmersiveMelodiesCompat.isPlayingStackNbt(null));
        assertFalse(ImmersiveMelodiesCompat.isPlayingStackNbt(new CompoundTag()));
    }

    @Test
    void melodyWithTrueOrMissingPlayingFlagIsPlaying() {
        CompoundTag active = new CompoundTag();
        active.putString("melody", "immersive_melodies:song.mid");
        active.putBoolean("playing", true);
        assertTrue(ImmersiveMelodiesCompat.isPlayingStackNbt(active));

        CompoundTag legacyMissingFlag = new CompoundTag();
        legacyMissingFlag.putString("melody", "immersive_melodies:song.mid");
        assertTrue(ImmersiveMelodiesCompat.isPlayingStackNbt(legacyMissingFlag));
    }

    @Test
    void pausedMelodyIsNotPlaying() {
        CompoundTag paused = new CompoundTag();
        paused.putString("melody", "immersive_melodies:song.mid");
        paused.putBoolean("playing", false);
        assertFalse(ImmersiveMelodiesCompat.isPlayingStackNbt(paused));
    }

    @Test
    void deselectedOrEmptyMelodyWithStalePlayingFlagIsNotPlaying() {
        CompoundTag deselected = new CompoundTag();
        deselected.putBoolean("playing", true);
        assertFalse(ImmersiveMelodiesCompat.isPlayingStackNbt(deselected));

        CompoundTag emptyMelody = new CompoundTag();
        emptyMelody.putString("melody", "");
        emptyMelody.putBoolean("playing", true);
        assertFalse(ImmersiveMelodiesCompat.isPlayingStackNbt(emptyMelody));
    }
}
