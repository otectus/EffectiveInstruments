package com.crims.effectiveinstruments.api;

import com.crims.effectiveinstruments.aura.AuraManager;
import com.crims.effectiveinstruments.compat.immersivemelodies.ImmersiveMelodiesAuraHandler;
import com.crims.effectiveinstruments.compat.immersivemelodies.ImmersiveMelodiesCompat;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;

import javax.annotation.Nullable;

/**
 * Stable integration surface for third-party instrument mods that want
 * Effective Instruments auras to react to their own playables without
 * relying on the Genshin Instruments event bus.
 *
 * <p>All methods must be called on the server thread. The instrument → aura
 * mapping (1.7.0: datapack files under
 * {@code data/<namespace>/effectiveinstruments/aura/instrument_map/}, optionally
 * overridden by {@code config/effective_instruments/instrument_auras.json}) governs
 * which auras are available per instrument id — map your instrument ids there to get
 * a default aura and the selector.
 *
 * <p><b>Two note calls.</b> {@link #notifyNotePlayed(ServerPlayer)} (kept
 * source-compatible) only records activity: it counts toward activation, but applies
 * nothing immediately and charges no wear — the periodic tick applies the aura.
 * {@link #notifyNotePlayed(ServerPlayer, NoteContext)} (1.7.0, opt-in) runs the full
 * played-note behaviour Genshin Instruments gets: session binding to the played hand
 * or placed block, held-note handling, the broken-instrument gate, immediate
 * application and wear on the played stack.
 *
 * <p>This package is the only supported extension point. Do not import
 * classes from {@code com.crims.effectiveinstruments.aura} or
 * {@code .network} directly from other mods; those are internal and may
 * change between releases.
 */
public final class EffectiveInstrumentsAPI {

    /**
     * Marks the player as having opened an instrument screen. This is the
     * authoritative "open" signal that permits aura activation — equivalent
     * to whatever instrument-open event your backend emits. Call this from
     * your mod's server-side instrument-open handler.
     */
    public static void notifyInstrumentOpen(ServerPlayer player) {
        AuraManager.onInstrumentOpen((Player) player);
    }

    /**
     * Annotates the player's current instrument id and triggers default-aura
     * auto-selection based on the mod's instrument mapping file. Safe to
     * call any time after {@link #notifyInstrumentOpen}. The authoritative
     * open flag is NOT changed by this call, so third-party mods cannot
     * use this to bypass the trust boundary.
     */
    public static void notifyInstrumentIdReceived(ServerPlayer player, ResourceLocation instrumentId) {
        AuraManager.onInstrumentIdReceived(player, instrumentId);
    }

    /**
     * Marks the player as having closed the instrument screen. Clears
     * aura selection and any tracked targets.
     */
    public static void notifyInstrumentClose(ServerPlayer player) {
        AuraManager.onInstrumentClose((Player) player);
    }

    /**
     * Registers a note played by the musician. Drives the sliding-window
     * activation-threshold check — auras only tick while this is being
     * called at sustained cadence.
     */
    public static void notifyNotePlayed(ServerPlayer player) {
        AuraManager.onNotePlayed(player);
    }

    /**
     * 1.7.0: what an addon knows about one played note.
     *
     * @param instrumentId the instrument's id (usually its item id)
     * @param hand         the hand holding the instrument, or {@code null} for a placed instrument
     * @param blockPos     the placed instrument's position, or {@code null} when held
     * @param phase        {@link NotePhase#TAP} for a tapped note; {@code ATTACK} / {@code RELEASE}
     *                     for the start and end of a held note (only the attack counts)
     */
    public record NoteContext(ResourceLocation instrumentId, @Nullable net.minecraft.world.InteractionHand hand,
                              @Nullable net.minecraft.core.BlockPos blockPos, NotePhase phase) {
        public static NoteContext held(ResourceLocation instrumentId, net.minecraft.world.InteractionHand hand) {
            return new NoteContext(instrumentId, hand, null, NotePhase.TAP);
        }
    }

    /** Phase of a played note (see {@link NoteContext}). */
    public enum NotePhase { TAP, ATTACK, RELEASE }

    /**
     * 1.7.0 opt-in: the full played-note behaviour (see the class doc).
     *
     * @return {@code true} when the played instrument is broken and the note should
     *         not sound (never for a release)
     */
    public static boolean notifyNotePlayed(ServerPlayer player, NoteContext note) {
        com.crims.effectiveinstruments.event.StationaryInstrumentNoteService.NotePhase phase = switch (note.phase()) {
            case TAP -> com.crims.effectiveinstruments.event.StationaryInstrumentNoteService.NotePhase.TAP;
            case ATTACK -> com.crims.effectiveinstruments.event.StationaryInstrumentNoteService.NotePhase.ATTACK;
            case RELEASE -> com.crims.effectiveinstruments.event.StationaryInstrumentNoteService.NotePhase.RELEASE;
        };
        return com.crims.effectiveinstruments.event.StationaryInstrumentNoteService.processPlayedNote(
                player, note.instrumentId(), note.hand(), note.blockPos(), phase);
    }

    /**
     * 1.7.0: authoritative open with the instrument actually opened (binds the session,
     * resolves the player's stored choice for it and sends it to the client).
     */
    public static void notifyInstrumentOpen(ServerPlayer player, ResourceLocation instrumentId,
                                            @Nullable net.minecraft.world.InteractionHand hand) {
        AuraManager.onInstrumentOpen(player, new com.crims.effectiveinstruments.aura.InstrumentSession(
                instrumentId, hand, null, player.level().dimension()));
    }

    // --- Mobile tier (1.3.0+, Immersive Melodies compat) ---

    /** True if the Immersive Melodies compatibility layer detected the mod at startup. */
    public static boolean isImmersiveMelodiesCompatActive() {
        return ImmersiveMelodiesCompat.isAvailable();
    }

    /**
     * Read-only snapshot of a player's mobile-tier state, or {@code null} if none.
     * Safe to call whether or not Immersive Melodies is installed — returns null
     * in the absent case. Intended for HUD addons, debugging tools, and telemetry;
     * do not mutate state based on this return value.
     */
    @Nullable
    public static MobileState getMobileState(ServerPlayer player) {
        ImmersiveMelodiesAuraHandler.MobileStateView view =
                ImmersiveMelodiesAuraHandler.getView(player.getUUID());
        if (view == null) return null;
        return new MobileState(view.instrumentId(), view.auraId(), view.affectedTargetCount());
    }

    /** Immutable snapshot returned by {@link #getMobileState}. */
    public record MobileState(
            @Nullable ResourceLocation instrumentId,
            String auraId,
            int affectedTargetCount
    ) {}

    private EffectiveInstrumentsAPI() {}
}
