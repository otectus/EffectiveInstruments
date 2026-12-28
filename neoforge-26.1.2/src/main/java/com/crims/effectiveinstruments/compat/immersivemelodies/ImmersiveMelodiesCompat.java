package com.crims.effectiveinstruments.compat.immersivemelodies;

import com.crims.effectiveinstruments.EffectiveInstrumentsMod;
import com.crims.effectiveinstruments.aura.MobileInstrumentAuraMapping;
import com.crims.effectiveinstruments.compat.TemporaryPropFilter;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.neoforged.fml.ModList;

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

    /** DataComponent keys IM writes on the held stack while a melody is selected / playing. */
    private static final String PLAYING_KEY = "playing";
    private static final String MELODY_KEY = "melody";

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
        for (ItemStack stack : java.util.List.of(entity.getMainHandItem(), entity.getOffhandItem())) {
            if (stack.isEmpty() || TemporaryPropFilter.isTemporaryProp(stack)) continue;
            Identifier itemId = BuiltInRegistries.ITEM.getKey(stack.getItem());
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
     * Matches IM 0.8.6+ {@code InstrumentItem.isPlaying(stack)}: a non-null {@code melody}
     * component must be present AND playback must not be paused ({@code playing=false}).
     * {@code InstrumentItem.deselect()} removes {@code melody} while leaving {@code playing=true}.
     */
    public static boolean isMarkedPlaying(ItemStack stack) {
        DataComponentType<?> melodyType = resolveComponentType(MELODY_KEY);
        DataComponentType<?> playingType = resolveComponentType(PLAYING_KEY);
        if (melodyType == null) return false;
        Object melodyVal = stack.get(melodyType);
        Object playingVal = playingType == null ? null : stack.get(playingType);
        return isPlayingStackComponents(melodyVal, playingVal);
    }

    /**
     * Resolves an IM DataComponentType without importing any {@code immersive_melodies} classes.
     * Note: IM 0.8.6 registers {@code "playing"} / {@code "melody"} with an unqualified string,
     * which NeoForge/Vanilla places in the {@code minecraft:} namespace, so we check
     * {@code immersive_melodies:<key>} first and fall back to {@code minecraft:<key>}.
     */
    @Nullable
    private static DataComponentType<?> resolveComponentType(String path) {
        DataComponentType<?> namespaced = BuiltInRegistries.DATA_COMPONENT_TYPE
                .getValue(Identifier.fromNamespaceAndPath(MODID, path));
        if (namespaced != null) return namespaced;
        return BuiltInRegistries.DATA_COMPONENT_TYPE.getValue(Identifier.withDefaultNamespace(path));
    }

    /** Pure component-value helper for {@link #isMarkedPlaying(ItemStack)} (unit-tested directly). */
    public static boolean isPlayingStackComponents(@Nullable Object melodyVal, @Nullable Object playingVal) {
        if (melodyVal == null) return false;
        if (melodyVal instanceof CharSequence s && s.isEmpty()) return false;
        return !Boolean.FALSE.equals(playingVal);
    }

    /** Returns the selected melody id stored on an IM stack, or {@code ""} when unset. */
    public static String readMelodyId(ItemStack stack) {
        if (stack.isEmpty()) return "";
        DataComponentType<?> melodyType = resolveComponentType(MELODY_KEY);
        if (melodyType == null) return "";
        Object val = stack.get(melodyType);
        return val == null ? "" : val.toString();
    }

    /** Result of {@link #findActivePlayingStack}: the instrument's registry id and its backing stack. */
    public record HeldInstrument(Identifier instrumentId, ItemStack stack) {}

    private ImmersiveMelodiesCompat() {}
}
