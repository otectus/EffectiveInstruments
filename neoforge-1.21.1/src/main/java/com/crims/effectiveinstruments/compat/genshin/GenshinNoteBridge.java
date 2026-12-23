package com.crims.effectiveinstruments.compat.genshin;

import com.crims.effectiveinstruments.aura.AuraManager;
import com.crims.effectiveinstruments.aura.InstrumentSession;
import com.crims.effectiveinstruments.durability.InstrumentDurability;
import com.crims.effectiveinstruments.event.StationaryInstrumentNoteService;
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

    /**
     * Process a single note event. Returns {@code true} only when the source note
     * event should be cancelled (played item instrument is broken and phase is not
     * {@code RELEASE}).
     */
    static boolean onNotePlayed(@Nullable Level level, boolean byPlayer, @Nullable Entity entity,
                                @Nullable ResourceLocation rawInstrumentId, Optional<InteractionHand> handOpt,
                                boolean isBlockInstrument, boolean isNotInstrument,
                                @Nullable BlockPos openBlockPos, @Nullable BlockPos metaPos,
                                StationaryInstrumentNoteService.NotePhase phase) {
        if (level == null || level.isClientSide()) return false;
        if (!byPlayer) return false;
        if (isNotInstrument) return false;
        if (!(entity instanceof ServerPlayer player)) return false;

        ResourceLocation instrumentId = normalizeInstrumentId(rawInstrumentId);
        InteractionHand hand = handOpt.orElse(null);
        BlockPos blockPos = null;
        if (isBlockInstrument) {
            hand = null;
            blockPos = openBlockPos != null ? openBlockPos : metaPos;
        }
        boolean cancel = StationaryInstrumentNoteService.processPlayedNote(player, instrumentId, hand, blockPos, phase);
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
