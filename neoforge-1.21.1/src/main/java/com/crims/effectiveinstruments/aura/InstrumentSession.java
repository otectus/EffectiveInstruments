package com.crims.effectiveinstruments.aura;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.Level;

import javax.annotation.Nullable;

/**
 * 1.7.0: the instrument a performer is actually playing, as observed by the server
 * (handoff §3 "Bind each action to the instrument actually being played").
 *
 * <p>Exactly one of {@code hand} (a held instrument) and {@code blockPos} (a placed
 * instrument, e.g. an Even More Instruments keyboard or koto) is normally set; both
 * are {@code null} when the backend did not say (API callers), in which case the
 * held stack whose item id matches {@code instrumentId} is used, main hand first.
 */
public record InstrumentSession(ResourceLocation instrumentId, @Nullable InteractionHand hand,
                                @Nullable BlockPos blockPos, ResourceKey<Level> dimension) {

    /** Maximum distance (blocks) between a player and the placed instrument they play. */
    public static final double PLACED_INSTRUMENT_RANGE = 8.0;

    public boolean isPlaced() {
        return blockPos != null;
    }

    /**
     * True when {@code other} only adds detail this session lacked: same instrument
     * and dimension, this session had no hand and no block, the other names a hand.
     */
    public boolean refinedBy(InstrumentSession other) {
        return other != null && hand == null && blockPos == null && other.blockPos == null
                && instrumentId.equals(other.instrumentId) && dimension.equals(other.dimension);
    }

    /** Same instrument in the same place (hand or block) — a note continues this session. */
    public boolean sameAs(InstrumentSession other) {
        return other != null && instrumentId.equals(other.instrumentId) && hand == other.hand
                && java.util.Objects.equals(blockPos, other.blockPos) && dimension.equals(other.dimension);
    }
}
