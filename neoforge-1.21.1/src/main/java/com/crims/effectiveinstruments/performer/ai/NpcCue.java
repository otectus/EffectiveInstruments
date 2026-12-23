package com.crims.effectiveinstruments.performer.ai;

import com.crims.effectiveinstruments.config.EIServerConfig;
import net.minecraft.core.Holder;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;

/**
 * 1.7.0 (handoff §5.3): audible NPC performance. Neither Genshin Instruments nor
 * Immersive Melodies offers a server API to make a non-player play, so EI plays a
 * short phrase of vanilla note sounds chosen to suit the instrument, at a musical
 * cadence, with the actual hand swinging. The sounds use the RECORDS category, so
 * every client's "Jukebox/Note Blocks" volume slider controls them, and attenuate
 * with distance like any sound. They never pass through a backend's note event, so
 * nothing comes back into Effective Instruments a second time.
 */
public final class NpcCue {

    /** Pentatonic scale degrees as note-block pitch steps (0–24). */
    private static final int[] SCALE = {6, 8, 10, 13, 15, 18, 20, 22};

    public static boolean enabled() {
        return EIServerConfig.safe(EIServerConfig.NPCS_CUE_ENABLED, Boolean.TRUE);
    }

    /** Play note {@code index} of the current phrase. */
    public static void playNote(ServerLevel level, LivingEntity performer, InteractionHand hand,
                                ResourceLocation instrumentId, int phraseSeed, int index) {
        performer.swing(hand, true);
        if (!enabled()) return;
        float volume = (float) (double) EIServerConfig.safe(EIServerConfig.NPCS_CUE_VOLUME, 0.6);
        if (volume <= 0f) return;
        int step = SCALE[Math.floorMod(phraseSeed * 31 + index * 7 + (index * index), SCALE.length)];
        float pitch = (float) Math.pow(2.0, (step - 12) / 12.0);
        level.playSound(null, performer.getX(), performer.getEyeY(), performer.getZ(),
                soundFor(instrumentId).value(), SoundSource.RECORDS, volume, pitch);
    }

    /** A vanilla note-block voice that suits the instrument's name. */
    static Holder<SoundEvent> soundFor(ResourceLocation id) {
        String p = id.getPath();
        if (p.contains("drum") || p.contains("basedrum")) return SoundEvents.NOTE_BLOCK_BASEDRUM;
        if (p.contains("snare") || p.contains("hat")) return SoundEvents.NOTE_BLOCK_SNARE;
        if (p.contains("flute") || p.contains("horn") || p.contains("trumpet") || p.contains("bagpipe")
                || p.contains("saxophone") || p.contains("trombone")) return SoundEvents.NOTE_BLOCK_FLUTE;
        if (p.contains("guitar") || p.contains("lute") || p.contains("ukulele") || p.contains("pipa")
                || p.contains("shamisen") || p.contains("banjo")) return SoundEvents.NOTE_BLOCK_GUITAR;
        if (p.contains("bell") || p.contains("triangle") || p.contains("chime")) return SoundEvents.NOTE_BLOCK_BELL;
        if (p.contains("xylophone") || p.contains("handpan")) return SoundEvents.NOTE_BLOCK_XYLOPHONE;
        if (p.contains("bass") || p.contains("didgeridoo")) return SoundEvents.NOTE_BLOCK_BASS;
        if (p.contains("keyboard") || p.contains("piano") || p.contains("bit")) return SoundEvents.NOTE_BLOCK_PLING;
        return SoundEvents.NOTE_BLOCK_HARP;
    }

    private NpcCue() {}
}
