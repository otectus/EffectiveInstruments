package com.crims.effectiveinstruments.compat.immersivemelodies;

import com.crims.effectiveinstruments.melody.NoteDomain;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;

/**
 * Server-observed Immersive Melodies free-play activity and authoritative MIDI note
 * identity (1.7.0 / 1.8.0).
 *
 * <p>IM's free-play screen sends {@code NoteBroadcastRequest(tone, velocity)} on key
 * attack ({@code velocity > 0}) and key release ({@code velocity <= 0}). Release
 * packets are ignored so held releases never refresh activity or advance patterns;
 * out-of-range MIDI tones or velocities are rejected before scheduling on the
 * server thread.
 */
public final class ImmersiveMelodiesFreePlay {

    private static volatile boolean hookApplied = false;
    private static volatile String hookDetail = "Immersive Melodies not installed";

    /** Called by the mixin plugin after it applied the free-play hook. */
    public static void markHookApplied() {
        hookApplied = true;
        hookDetail = "server NoteBroadcastRequest(tone, velocity) hook active";
    }

    /** Called by the mixin plugin when it decided not to apply the hook. */
    public static void markHookUnavailable(String detail) {
        hookApplied = false;
        hookDetail = detail;
    }

    public static boolean hookApplied() {
        return hookApplied;
    }

    public static String hookDetail() {
        return hookDetail;
    }

    /** Legacy activity-only entry point (no pitch data). */
    public static void onNoteBroadcast(Player player) {
        if (!(player instanceof ServerPlayer sp)) return;
        MinecraftServer server = sp.level().getServer();
        if (server == null) return;
        if (server.isSameThread()) {
            ImmersiveMelodiesAuraHandler.onVerifiedFreePlayNote(sp, null);
        } else {
            server.execute(() -> ImmersiveMelodiesAuraHandler.onVerifiedFreePlayNote(sp, null));
        }
    }

    /** 1.8.0: authoritative entry point from {@code NoteBroadcastRequestMixin}. */
    public static void onNoteBroadcast(Player player, int tone, int velocity) {
        if (!(player instanceof ServerPlayer sp)) return;
        // Key release / note-off (velocity <= 0) never counts as activity or advances a pattern.
        if (velocity <= 0) return;
        if (velocity > 127) return;
        String canonicalNote = NoteDomain.fromMidiTone(tone);
        if (canonicalNote == null) return;
        MinecraftServer server = sp.level().getServer();
        if (server == null) return;
        if (server.isSameThread()) {
            ImmersiveMelodiesAuraHandler.onVerifiedFreePlayNote(sp, canonicalNote);
        } else {
            server.execute(() -> ImmersiveMelodiesAuraHandler.onVerifiedFreePlayNote(sp, canonicalNote));
        }
    }

    private ImmersiveMelodiesFreePlay() {}
}
