package com.crims.effectiveinstruments.event;

import com.crims.effectiveinstruments.aura.AuraManager;
import com.crims.effectiveinstruments.aura.AuraPreset;
import com.crims.effectiveinstruments.aura.InstrumentSession;
import com.crims.effectiveinstruments.aura.SelectionMode;
import com.crims.effectiveinstruments.compat.immersivemelodies.ImmersiveMelodiesAuraHandler;
import com.crims.effectiveinstruments.config.EIServerConfig;
import com.crims.effectiveinstruments.durability.InstrumentDurability;
import com.crims.effectiveinstruments.performer.IAuraPerformer;
import com.crims.effectiveinstruments.util.GameClock;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.core.registries.BuiltInRegistries;

import javax.annotation.Nullable;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Backend-agnostic note pipeline (1.7.0, handoff §3).
 *
 * <ul>
 *   <li><b>One count per played note.</b> A held note counts on its attack only; its
 *       release neither counts nor wears, and is never cancelled (even on a stack
 *       that just broke), so the audible note always ends.</li>
 *   <li><b>The instrument actually played.</b> The backend reports the hand or the
 *       placed block; wear is charged to that stack only, after checking it really
 *       is the reported instrument. Placed instruments carry no wear (their backends
 *       give no durable per-block identity) and must stay within reach.</li>
 *   <li>Broken-state gate on the played stack only, polarity-aware wear (Off /
 *       practice wears per {@code general.practiceModeWearsInstrument}), throttled
 *       per-player broken / low-durability messages.</li>
 * </ul>
 * <b>No backend imports.</b>
 */
public final class StationaryInstrumentNoteService {

    /** What kind of note event this is. */
    public enum NotePhase {
        /** A tapped note: counts once. */
        TAP,
        /** A held note starting: counts once. */
        ATTACK,
        /** A held note ending: never counts, wears or cancels. */
        RELEASE
    }

    private static final Map<UUID, Long> LAST_BROKEN_TICK = new HashMap<>();
    private static final Map<UUID, Long> LAST_LOW_TICK = new HashMap<>();

    /** Pre-1.7.0 entry point (API backends): a tapped note, no hand or block information. */
    public static boolean processPlayedNote(ServerPlayer serverPlayer, @Nullable ResourceLocation instrumentId) {
        return processPlayedNote(serverPlayer, instrumentId, null, null, NotePhase.TAP);
    }

    /**
     * Run the note pipeline for a player's note.
     *
     * @return {@code true} when the source event should be cancelled (the played
     *         instrument is broken); never for {@link NotePhase#RELEASE}
     */
    public static boolean processPlayedNote(ServerPlayer player, @Nullable ResourceLocation instrumentId,
                                            @Nullable InteractionHand hand, @Nullable BlockPos blockPos,
                                            NotePhase phase) {
        if (phase == NotePhase.RELEASE) return false;

        // Resolve and bind the session this note belongs to.
        ResourceLocation instrument = instrumentId;
        InteractionHand playedHand = hand;
        ItemStack stack = null;
        if (blockPos == null) {
            if (playedHand != null) {
                ItemStack inHand = player.getItemInHand(playedHand);
                ResourceLocation heldId = inHand.isEmpty() ? null : BuiltInRegistries.ITEM.getKey(inHand.getItem());
                if (instrument != null && !instrument.equals(heldId)) {
                    return false;
                }
                stack = inHand;
                if (instrument == null && heldId != null) instrument = heldId;
            } else if (instrument != null) {
                for (InteractionHand h : InteractionHand.values()) {
                    ItemStack inHand = player.getItemInHand(h);
                    if (instrument.equals(BuiltInRegistries.ITEM.getKey(inHand.getItem()))) {
                        stack = inHand;
                        playedHand = h;
                        break;
                    }
                }
            }
        } else {
            // Placed instrument: must be loaded, present and within reach.
            if (!player.level().isLoaded(blockPos)) return false;
            net.minecraft.world.level.block.state.BlockState bs = player.level().getBlockState(blockPos);
            ResourceLocation blockId = BuiltInRegistries.BLOCK.getKey(bs.getBlock());
            if (!AuraManager.isValidPlacedBlockState(instrument, blockId, bs)) {
                return false;
            }
            double r = InstrumentSession.PLACED_INSTRUMENT_RANGE;
            if (player.distanceToSqr(blockPos.getCenter()) > r * r) return false;
            if (instrument == null) instrument = blockId;
        }
        if (instrument == null) return false;

        AuraManager.PlayerAuraState state = AuraManager.getState(player.getUUID());
        InstrumentSession session = new InstrumentSession(instrument, blockPos == null ? playedHand : null, blockPos,
                player.level().dimension());
        if (state == null || state.getSession() == null
                || !(state.getSession().sameAs(session) || state.getSession().refinedBy(session))) {
            AuraManager.onInstrumentOpen(player, session);
        } else if (state.getSession().refinedBy(session)) {
            AuraManager.onInstrumentOpen(player, session);
        }

        if (stack != null && InstrumentDurability.isBroken(stack)) {
            sendBrokenMessageOncePerSecond(player, stack);
            AuraManager.onInstrumentBroken(player);
            return true;
        }

        AuraManager.onNotePlayed(player);
        AuraManager.applyAuraNow(player);

        if (stack != null && !stack.isEmpty()) chargeNote(player, stack);
        return false;
    }

    private static void chargeNote(ServerPlayer player, ItemStack stack) {
        if (!EIServerConfig.isDurabilityEnabledSafe()) return;
        int cost = resolveCost(player.getUUID());
        if (cost <= 0) return;
        int before = InstrumentDurability.getCurrent(stack);
        int max = InstrumentDurability.getMax(stack);
        if (InstrumentDurability.damage(stack, cost, player)) {
            AuraManager.onInstrumentBroken(player);
            sendBrokenMessageOncePerSecond(player, stack);
        } else if (max > 0) {
            int after = Math.max(0, before - cost);
            int warnThreshold = Math.max(1, max / 10);
            if (after <= warnThreshold && before > warnThreshold) {
                sendLowDurabilityMessageOncePerSecond(player, stack);
            }
        }
    }

    /** Per-note wear for a performer's current choice (offensive multiplier, practice policy). */
    static int resolveCost(UUID performer) {
        int base = EIServerConfig.safe(EIServerConfig.DURABILITY_COST_PER_NOTE, 1);
        AuraManager.PlayerAuraState state = AuraManager.getState(performer);
        if (state == null) return base;
        if (state.getMode() == SelectionMode.OFF
                && !EIServerConfig.safe(EIServerConfig.PRACTICE_MODE_WEARS_INSTRUMENT, Boolean.TRUE)) {
            return 0;
        }
        AuraPreset aura = state.getSelectedAura();
        if (aura != null && aura.isOffensive()) {
            return base * EIServerConfig.safe(EIServerConfig.OFFENSIVE_DURABILITY_COST_MULT, 2);
        }
        return base;
    }

    private static void sendBrokenMessageOncePerSecond(ServerPlayer player, ItemStack stack) {
        long now = player.level().getGameTime();
        Long last = LAST_BROKEN_TICK.get(player.getUUID());
        if (GameClock.within(now, last == null ? GameClock.NEVER : last, 20)) return;
        LAST_BROKEN_TICK.put(player.getUUID(), now);
        player.displayClientMessage(
                Component.translatable("message.effectiveinstruments.durability_broken", stack.getHoverName())
                        .withStyle(ChatFormatting.RED), true);
    }

    private static void sendLowDurabilityMessageOncePerSecond(ServerPlayer player, ItemStack stack) {
        long now = player.level().getGameTime();
        Long last = LAST_LOW_TICK.get(player.getUUID());
        if (GameClock.within(now, last == null ? GameClock.NEVER : last, 20)) return;
        LAST_LOW_TICK.put(player.getUUID(), now);
        player.displayClientMessage(
                Component.translatable("message.effectiveinstruments.durability_low", stack.getHoverName())
                        .withStyle(ChatFormatting.GOLD), true);
    }

    /** Drop throttle state when a player logs out. */
    public static void onPlayerLogout(UUID playerId) {
        LAST_BROKEN_TICK.remove(playerId);
        LAST_LOW_TICK.remove(playerId);
    }

    /** Server stopped. */
    public static void clearForServerStop() {
        LAST_BROKEN_TICK.clear();
        LAST_LOW_TICK.clear();
    }

    /**
     * Note from an NPC performer goal (or a player wrapped as a performer). The
     * caller passes the stack it plays; an empty stack is not a note (the NPC no
     * longer holds an instrument) and does nothing.
     *
     * @return true if the note must not sound (broken instrument)
     */
    public static boolean processNote(IAuraPerformer performer, ItemStack instrument) {
        if (performer.entity() instanceof ServerPlayer sp) {
            ResourceLocation id = instrument.isEmpty() ? null : BuiltInRegistries.ITEM.getKey(instrument.getItem());
            return processPlayedNote(sp, id, performer.instrumentHand(), null, NotePhase.TAP);
        }
        if (instrument.isEmpty()) return false;
        if (InstrumentDurability.isBroken(instrument)) {
            AuraManager.onInstrumentBroken(performer.entity());
            return true;
        }
        AuraManager.onNotePlayed(performer);
        AuraManager.applyAuraNow(performer);
        if (EIServerConfig.isDurabilityEnabledSafe()) {
            int cost = resolveCost(performer.entity().getUUID());
            if (cost > 0 && InstrumentDurability.damage(instrument, cost, null)) {
                AuraManager.onInstrumentBroken(performer.entity());
            }
        }
        return false;
    }

    private StationaryInstrumentNoteService() {}
}
