package com.crims.effectiveinstruments.compat.genshin;

import com.crims.effectiveinstruments.aura.AuraManager;
import com.crims.effectiveinstruments.aura.BuffTier;
import com.crims.effectiveinstruments.aura.InstrumentSession;
import com.crims.effectiveinstruments.durability.InstrumentDurability;
import com.crims.effectiveinstruments.event.StationaryInstrumentNoteService;
import com.crims.effectiveinstruments.melody.NoteDomain;
import com.crims.effectiveinstruments.melody.NoteIdentityCapability;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.core.registries.BuiltInRegistries;

import javax.annotation.Nullable;
import java.util.Optional;

/**
 * Shared stationary backend logic called by both {@link Genshin52EventAdapter} and
 * {@link Genshin51LegacyEventAdapter}. Imports no GI or Architectury types.
 */
final class GenshinNoteBridge {

    private static final ResourceLocation EMI_KEYBOARD_STAND = ResourceLocation.fromNamespaceAndPath("evenmoreinstruments", "keyboard_stand");
    private static final ResourceLocation EMI_KEYBOARD = ResourceLocation.fromNamespaceAndPath("evenmoreinstruments", "keyboard");

    /** Activity-only overload preserved for legacy callers. */
    static boolean onNotePlayed(@Nullable Level level, boolean byPlayer, @Nullable Entity entity,
                                @Nullable ResourceLocation rawInstrumentId, Optional<InteractionHand> handOpt,
                                boolean isBlockInstrument, boolean isNotInstrument,
                                @Nullable BlockPos openBlockPos, @Nullable BlockPos metaPos,
                                StationaryInstrumentNoteService.NotePhase phase) {
        if (level == null || level.isClientSide() || !byPlayer || isNotInstrument || !(entity instanceof ServerPlayer player)) {
            return false;
        }
        ResourceLocation instrumentId = normalizeInstrumentId(rawInstrumentId);
        InteractionHand hand = isBlockInstrument ? null : handOpt.orElse(null);
        if (!isBlockInstrument && hand == null) return false;
        BlockPos blockPos = isBlockInstrument ? (openBlockPos != null ? openBlockPos : metaPos) : null;
        boolean cancel = StationaryInstrumentNoteService.processPlayedNote(
                player, instrumentId, hand, blockPos, phase, NoteIdentityCapability.ACTIVITY_ONLY, null);
        return cancel && phase != StationaryInstrumentNoteService.NotePhase.RELEASE;
    }

    /**
     * Process a single server-verified GI/EMI note event with sound index, pitch, and
     * optional grid button coordinates. Returns {@code true} only when the source
     * note event should be cancelled (played item instrument is broken and phase is
     * not {@code RELEASE}).
     */
    static boolean onNotePlayed(@Nullable Level level, boolean byPlayer, @Nullable Entity entity,
                                @Nullable ResourceLocation rawInstrumentId, Optional<InteractionHand> handOpt,
                                boolean isBlockInstrument, boolean isNotInstrument,
                                @Nullable BlockPos openBlockPos, @Nullable BlockPos metaPos,
                                StationaryInstrumentNoteService.NotePhase phase,
                                int soundIndex, int pitch, int gridRow, int gridCol) {
        if (level == null || level.isClientSide()) return false;
        if (!byPlayer) return false;
        if (isNotInstrument) return false;
        if (!(entity instanceof ServerPlayer player)) return false;
        if (phase == StationaryInstrumentNoteService.NotePhase.RELEASE) return false;

        ResourceLocation instrumentId = normalizeInstrumentId(rawInstrumentId);
        InteractionHand hand = handOpt.orElse(null);
        BlockPos blockPos = null;
        if (isBlockInstrument) {
            hand = null;
            blockPos = openBlockPos != null ? openBlockPos : metaPos;
            if (instrumentId == null && blockPos != null && level.isLoaded(blockPos)) {
                instrumentId = normalizeInstrumentId(
                        BuiltInRegistries.BLOCK.getKey(level.getBlockState(blockPos).getBlock()));
            }
        } else {
            if (hand == null) return false;
            if (instrumentId == null) {
                ItemStack held = player.getItemInHand(hand);
                if (!held.isEmpty()) instrumentId = normalizeInstrumentId(BuiltInRegistries.ITEM.getKey(held.getItem()));
            }
        }

        String canonicalNote = null;
        NoteIdentityCapability capability = NoteIdentityCapability.UNAVAILABLE;
        if (instrumentId != null) {
            NoteDomain domain = NoteDomain.forInstrument(instrumentId.toString(), BuffTier.STATIONARY);
            canonicalNote = NoteDomain.fromGenshinSound(domain, soundIndex, pitch, gridRow, gridCol);
            if (canonicalNote == null) {
                // Out-of-range sound index, out-of-range pitch, or spoofed grid button metadata:
                // preserve normal audio without granting EI gameplay credit.
                return false;
            }
            capability = NoteIdentityCapability.NOTE_IDENTITY_VERIFIED;
        }
        boolean cancel = StationaryInstrumentNoteService.processPlayedNote(
                player, instrumentId, hand, blockPos, phase, capability, canonicalNote);
        return cancel && phase != StationaryInstrumentNoteService.NotePhase.RELEASE;
    }

    /** Process an open/close state transition from GI. */
    static void onOpenStateChanged(boolean isOpen, @Nullable Player player,
                                   Optional<BlockPos> posOpt, Optional<InteractionHand> handOpt) {
        if (player == null || player.level().isClientSide()) return;
        if (!(player instanceof ServerPlayer sp)) return;
        if (!isOpen) {
            AuraManager.onInstrumentClose(sp);
            return;
        }
        if (posOpt.isPresent()) {
            BlockPos pos = posOpt.get();
            ResourceLocation id = normalizeInstrumentId(
                    BuiltInRegistries.BLOCK.getKey(sp.level().getBlockState(pos).getBlock()));
            if (id != null) {
                AuraManager.onInstrumentOpen(sp, new InstrumentSession(id, null, pos, sp.level().dimension()));
            } else {
                AuraManager.onInstrumentOpen(sp, null);
            }
            return;
        }
        InteractionHand hand = handOpt.orElse(InteractionHand.MAIN_HAND);
        ItemStack stack = sp.getItemInHand(hand);
        if (InstrumentDurability.isBroken(stack)) {
            sp.displayClientMessage(Component.translatable("message.effectiveinstruments.broken_on_open",
                    stack.getHoverName()).withStyle(ChatFormatting.RED), false);
            return;
        }
        ResourceLocation id = stack.isEmpty() ? null : normalizeInstrumentId(BuiltInRegistries.ITEM.getKey(stack.getItem()));
        AuraManager.onInstrumentOpen(sp, id == null ? null : new InstrumentSession(id, hand, null, sp.level().dimension()));
    }

    @Nullable
    static ResourceLocation normalizeInstrumentId(@Nullable ResourceLocation id) {
        if (id != null && EMI_KEYBOARD_STAND.equals(id)) return EMI_KEYBOARD;
        return id;
    }

    private GenshinNoteBridge() {}
}
