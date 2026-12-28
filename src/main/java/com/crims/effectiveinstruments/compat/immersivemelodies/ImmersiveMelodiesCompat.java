package com.crims.effectiveinstruments.compat.immersivemelodies;

import com.crims.effectiveinstruments.EffectiveInstrumentsMod;
import com.crims.effectiveinstruments.aura.MobileInstrumentAuraMapping;
import com.crims.effectiveinstruments.compat.TemporaryPropFilter;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.registries.ForgeRegistries;

import javax.annotation.Nullable;

/**
 * Quarantined bridge to Immersive Melodies. <b>Imports no IM classes</b> —
 * the only coupling is the mod id string, the NBT key {@code "playing"} that IM
 * writes to an instrument's ItemStack, and the registry-id match against the
 * mobile mapping. If IM changes its NBT format, this bridge silently falls
 * back to "no mobile buff" rather than crashing.
 *
 * <p>The upgrade doc originally proposed a {@code Class.forName} + reflection
 * bridge; we dropped it in favor of NBT+registry matching because:
 * <ul>
 *   <li>No {@code NoClassDefFoundError} risk when IM is absent.</li>
 *   <li>IM's NBT keys are part of its save format, so they're effectively frozen.</li>
 *   <li>The hot path (per-player per-pulse) avoids reflection.</li>
 * </ul>
 *
 * <p>Free-play coverage: this bridge only sees {@code playing=true} (autoplay
 * + selected-melody playback). Free-play keyboard / MIDI input doesn't flip
 * the NBT, so the screen-open path on
 * {@link ImmersiveMelodiesAuraHandler#onScreenOpened} (1.4.3+) covers that
 * case via the client-side {@code InstrumentOpenC2SPacket}.
 */
public final class ImmersiveMelodiesCompat {

    /** Mod id as declared in IM's {@code mods.toml}. */
    public static final String MODID = "immersive_melodies";

    /** Server-side free-play note handler hooked by {@code mixin/NoteBroadcastRequestMixin}. */
    private static final String FREE_PLAY_HOOK_TARGET = "immersive_melodies.network.c2s.NoteBroadcastRequest";
    private static final String FREE_PLAY_HOOK_DECISION = "effectiveinstruments.im.hooks.decision";
    private static final String FREE_PLAY_HOOK_APPLIED = "effectiveinstruments.im.hooks.applied";

    /** NBT keys IM writes on the held stack while a melody is selected / playing. */
    private static final String PLAYING_TAG_KEY = "playing";
    private static final String MELODY_TAG_KEY = "melody";

    private static boolean available = false;

    public static void init() {
        available = ModList.get().isLoaded(MODID);
        if (available) {
            EffectiveInstrumentsMod.LOGGER.info(
                    "Immersive Melodies detected — mobile tier compat enabled");
            // 1.7.0: server-observed free-play. Loading the hook target (without
            // initialising it) makes the gate decide; the result says whether
            // free-play notes count as verified playback for spell auras.
            try {
                Class.forName(FREE_PLAY_HOOK_TARGET, false, ImmersiveMelodiesCompat.class.getClassLoader());
            } catch (ClassNotFoundException | LinkageError ignored) {
                // Older/newer IM without the handler: reported below.
            }
            String decision = System.getProperty(FREE_PLAY_HOOK_DECISION, "");
            String applied = System.getProperty(FREE_PLAY_HOOK_APPLIED, "");
            if (decision.startsWith("apply:") && !applied.isEmpty()) {
                ImmersiveMelodiesFreePlay.markHookApplied();
                EffectiveInstrumentsMod.LOGGER.info("Immersive Melodies free-play hook active ({})", decision.substring(6));
            } else {
                String why = decision.startsWith("skip:") ? decision.substring(5)
                        : decision.startsWith("apply:") ? "hook did not apply" : "hook plugin never ran";
                ImmersiveMelodiesFreePlay.markHookUnavailable(why);
                EffectiveInstrumentsMod.LOGGER.warn(
                        "Immersive Melodies free-play hook unavailable ({}): free-play will not cast spell auras; "
                                + "autoplay still does", why);
            }
        } else {
            EffectiveInstrumentsMod.LOGGER.debug(
                    "Immersive Melodies not present — mobile tier compat inactive");
        }
    }

    public static boolean isAvailable() {
        return available;
    }

    /**
     * Find the first held stack (main or off hand) whose registry id has a mobile
     * mapping entry AND whose NBT indicates active playback. Returns {@code null}
     * if no hand slot qualifies. Also returns null when compat is unavailable.
     */
    @Nullable
    public static HeldInstrument findActivePlayingStack(ServerPlayer player) {
        return findActivePlayingStack((LivingEntity) player);
    }

    /**
     * 1.6.0: entity-generic overload. {@code getHandSlots()} lives on
     * {@link LivingEntity}, so the same iteration applies to NPC performers.
     */
    @Nullable
    public static HeldInstrument findActivePlayingStack(LivingEntity entity) {
        if (!available) return null;

        HeldInstrument brokenMatch = null;
        for (ItemStack stack : entity.getHandSlots()) {
            if (stack.isEmpty() || TemporaryPropFilter.isTemporaryProp(stack)) continue;
            ResourceLocation itemId = ForgeRegistries.ITEMS.getKey(stack.getItem());
            if (itemId == null) continue;
            if (!MobileInstrumentAuraMapping.hasMapping(itemId)) continue;
            if (!isMarkedPlaying(stack)) continue;
            if (com.crims.effectiveinstruments.durability.InstrumentDurability.isBroken(stack)) {
                if (brokenMatch == null) brokenMatch = new HeldInstrument(itemId, stack);
                continue;
            }
            return new HeldInstrument(itemId, stack);
        }
        return brokenMatch;
    }

    /**
     * Matches IM 0.8.x {@code InstrumentItem.isPlaying(stack)}: a non-empty {@code melody}
     * must be selected AND playback must not be paused ({@code playing=false}).
     * {@code InstrumentItem.deselect()} removes {@code melody} while leaving {@code playing=true},
     * so checking {@code melody} prevents stopped/deselected instruments from staying active.
     */
    public static boolean isMarkedPlaying(ItemStack stack) {
        return isPlayingStackNbt(stack.getTag());
    }

    /** Pure NBT helper for {@link #isMarkedPlaying(ItemStack)} (unit-tested directly). */
    public static boolean isPlayingStackNbt(@Nullable CompoundTag tag) {
        if (tag == null) return false;
        if (tag.getString(MELODY_TAG_KEY).isEmpty()) return false;
        boolean paused = tag.contains(PLAYING_TAG_KEY) && !tag.getBoolean(PLAYING_TAG_KEY);
        return !paused;
    }

    /** Returns the selected melody id stored on an IM stack, or {@code ""} when unset. */
    public static String readMelodyId(ItemStack stack) {
        if (stack.isEmpty()) return "";
        CompoundTag tag = stack.getTag();
        return tag != null ? tag.getString(MELODY_TAG_KEY) : "";
    }

    /** Result of {@link #findActivePlayingStack}: the instrument's registry id and its backing stack. */
    public record HeldInstrument(ResourceLocation instrumentId, ItemStack stack) {}

    private ImmersiveMelodiesCompat() {}
}
