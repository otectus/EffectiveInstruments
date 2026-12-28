package com.crims.effectiveinstruments.api;

import com.crims.effectiveinstruments.aura.AuraManager;
import com.crims.effectiveinstruments.aura.AuraRegistry;
import com.crims.effectiveinstruments.aura.BuffTier;
import com.crims.effectiveinstruments.compat.immersivemelodies.ImmersiveMelodiesAuraHandler;
import com.crims.effectiveinstruments.compat.immersivemelodies.ImmersiveMelodiesCompat;
import com.crims.effectiveinstruments.event.StationaryInstrumentNoteService;
import com.crims.effectiveinstruments.melody.BackendCapabilityMatrix;
import com.crims.effectiveinstruments.melody.NoteDomain;
import com.crims.effectiveinstruments.melody.NoteIdentityCapability;
import com.crims.effectiveinstruments.performer.IAuraPerformer;
import com.crims.effectiveinstruments.performer.PerformerRegistry;
import com.crims.effectiveinstruments.performer.PerformerTier;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

import javax.annotation.Nullable;
import java.util.Objects;
import java.util.Optional;

/**
 * Stable integration surface for third-party instrument and RPG companion mods
 * interacting with Effective Instruments on the server thread.
 *
 * <p>All 1.3.0–1.7.x overloads remain source- and binary-compatible. 1.8.0 adds
 * optional pitch/token-verified note contexts ({@link VerifiedNoteContext}) and
 * runtime note-identity capability queries so external backends and verified NPC
 * note-emitters can participate in ordered melodic invocation without fabricating
 * pitches for legacy callers.
 */
public final class EffectiveInstrumentsAPI {

    public static void notifyInstrumentOpen(ServerPlayer player) {
        AuraManager.onInstrumentOpen((Player) player);
    }

    public static void notifyInstrumentIdReceived(ServerPlayer player, ResourceLocation instrumentId) {
        AuraManager.onInstrumentIdReceived(player, instrumentId);
    }

    public static void notifyInstrumentClose(ServerPlayer player) {
        AuraManager.onInstrumentClose((Player) player);
    }

    /** Legacy activity-only note notification (no note identity). */
    public static void notifyNotePlayed(ServerPlayer player) {
        AuraManager.onNotePlayed(player);
    }

    /**
     * 1.7.0: activity-only note context with session hand/block and phase.
     */
    public record NoteContext(ResourceLocation instrumentId, @Nullable InteractionHand hand,
                              @Nullable BlockPos blockPos, NotePhase phase) {
        public static NoteContext held(ResourceLocation instrumentId, InteractionHand hand) {
            return new NoteContext(instrumentId, hand, null, NotePhase.TAP);
        }
    }

    /** Phase of a played note (see {@link NoteContext} and {@link VerifiedNoteContext}). */
    public enum NotePhase { TAP, ATTACK, RELEASE }

    /**
     * 1.7.0 opt-in: activity-only played-note pipeline with session binding and wear.
     *
     * @return {@code true} when the played instrument is broken and the note should
     *         not sound (never for a release)
     */
    public static boolean notifyNotePlayed(ServerPlayer player, NoteContext note) {
        StationaryInstrumentNoteService.NotePhase phase = toInternalPhase(note.phase());
        return StationaryInstrumentNoteService.processPlayedNote(
                player, note.instrumentId(), note.hand(), note.blockPos(), phase);
    }

    /**
     * 1.8.0 opt-in: server-verified played-note context carrying a canonical or
     * domain-normalizable {@code noteToken} for ordered melodic aura invocation.
     *
     * @param instrumentId instrument item/block id
     * @param hand         played hand, or {@code null} for a placed block instrument
     * @param blockPos     placed instrument position, or {@code null} when held
     * @param phase        {@link NotePhase#TAP}, {@link NotePhase#ATTACK}, or {@link NotePhase#RELEASE}
     * @param noteToken    authoritative note token in the instrument's {@link NoteDomain}
     */
    public record VerifiedNoteContext(ResourceLocation instrumentId, @Nullable InteractionHand hand,
                                      @Nullable BlockPos blockPos, NotePhase phase, String noteToken) {
        public VerifiedNoteContext {
            Objects.requireNonNull(instrumentId, "instrumentId");
            Objects.requireNonNull(phase, "phase");
            Objects.requireNonNull(noteToken, "noteToken");
        }

        public static VerifiedNoteContext held(ResourceLocation instrumentId, InteractionHand hand, String noteToken) {
            return new VerifiedNoteContext(instrumentId, hand, null, NotePhase.TAP, noteToken);
        }

        public static VerifiedNoteContext placed(ResourceLocation instrumentId, BlockPos blockPos, String noteToken) {
            return new VerifiedNoteContext(instrumentId, null, blockPos, NotePhase.TAP, noteToken);
        }
    }

    /**
     * 1.8.0 opt-in: server-verified note pipeline participating in melodic pattern
     * invocation when the note token validates against the instrument's resolved
     * {@link NoteDomain}. Invalid note tokens are rejected without granting pattern
     * progress or activity.
     *
     * @return {@code true} when the played instrument is broken and the note should
     *         not sound (never for a release)
     */
    public static boolean notifyNotePlayed(ServerPlayer player, VerifiedNoteContext note) {
        StationaryInstrumentNoteService.NotePhase phase = toInternalPhase(note.phase());
        if (phase == StationaryInstrumentNoteService.NotePhase.RELEASE) return false;
        NoteDomain domain = AuraRegistry.resolvedPatterns(BuffTier.STATIONARY, note.instrumentId()).domain();
        String canonical = domain.normalizeToken(note.noteToken());
        if (canonical == null) return false;
        return StationaryInstrumentNoteService.processPlayedNote(
                player, note.instrumentId(), note.hand(), note.blockPos(), phase,
                NoteIdentityCapability.NOTE_IDENTITY_VERIFIED, canonical);
    }

    /**
     * 1.8.0 opt-in: verified note notification from a registered NPC note-emitter
     * when {@code melodicInvocation.npcPatternPolicy} is {@code REQUIRE_VERIFIED_EMITTER}
     * (or {@code LEGACY_AUTOMATIC}).
     *
     * @return {@code true} when the held instrument is broken and the note should not sound
     */
    public static boolean notifyNpcNotePlayed(LivingEntity npcEntity, ItemStack instrument, VerifiedNoteContext note) {
        StationaryInstrumentNoteService.NotePhase phase = toInternalPhase(note.phase());
        if (phase == StationaryInstrumentNoteService.NotePhase.RELEASE) return false;
        if (npcEntity == null || instrument == null || instrument.isEmpty()) return false;
        Optional<IAuraPerformer> wrapped = PerformerRegistry.wrap(npcEntity, PerformerTier.STATIONARY);
        if (wrapped.isEmpty()) return false;
        NoteDomain domain = AuraRegistry.resolvedPatterns(BuffTier.STATIONARY, note.instrumentId()).domain();
        String canonical = domain.normalizeToken(note.noteToken());
        if (canonical == null) return false;
        return StationaryInstrumentNoteService.processVerifiedNpcNote(wrapped.get(), instrument, phase, canonical);
    }

    /**
     * 1.7.0: authoritative open with the instrument actually opened (binds the session,
     * resolves the player's stored choice for it and sends it to the client).
     */
    public static void notifyInstrumentOpen(ServerPlayer player, ResourceLocation instrumentId,
                                            @Nullable InteractionHand hand) {
        AuraManager.onInstrumentOpen(player, new com.crims.effectiveinstruments.aura.InstrumentSession(
                instrumentId, hand, null, player.level().dimension()));
    }

    // --- Mobile tier & capability queries ---

    public static boolean isImmersiveMelodiesCompatActive() {
        return ImmersiveMelodiesCompat.isAvailable();
    }

    public static NoteIdentityCapability getStationaryNoteCapability() {
        return BackendCapabilityMatrix.capabilityOf(BackendCapabilityMatrix.PathKind.STATIONARY_MANUAL_GI);
    }

    public static NoteIdentityCapability getMobileManualNoteCapability() {
        return BackendCapabilityMatrix.capabilityOf(BackendCapabilityMatrix.PathKind.MOBILE_MANUAL_IM);
    }

    public static NoteIdentityCapability getMobileAutoplayNoteCapability() {
        return BackendCapabilityMatrix.capabilityOf(BackendCapabilityMatrix.PathKind.MOBILE_AUTOPLAY_IM);
    }

    @Nullable
    public static MobileState getMobileState(ServerPlayer player) {
        ImmersiveMelodiesAuraHandler.MobileStateView view =
                ImmersiveMelodiesAuraHandler.getView(player.getUUID());
        if (view == null) return null;
        return new MobileState(view.instrumentId(), view.auraId(), view.affectedTargetCount());
    }

    public record MobileState(
            @Nullable ResourceLocation instrumentId,
            String auraId,
            int affectedTargetCount
    ) {}

    private static StationaryInstrumentNoteService.NotePhase toInternalPhase(NotePhase phase) {
        return switch (phase) {
            case TAP -> StationaryInstrumentNoteService.NotePhase.TAP;
            case ATTACK -> StationaryInstrumentNoteService.NotePhase.ATTACK;
            case RELEASE -> StationaryInstrumentNoteService.NotePhase.RELEASE;
        };
    }

    private EffectiveInstrumentsAPI() {}
}
