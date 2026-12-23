package com.crims.effectiveinstruments.compat.immersivemelodies;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;

/**
 * Server-observed Immersive Melodies free-play activity (1.7.0).
 *
 * <p>IM's free-play screen sends one {@code NoteBroadcastRequest} to the server per
 * played note; the server relays it to nearby players as audible sound. EI hooks
 * that server-side handler (a string-targeted mixin under
 * {@code compat/immersivemelodies/mixin}, gated by a version-aware plugin), so a
 * free-play note is real playback evidence the server itself observed — no EI
 * client telemetry is involved. The note carries no instrument id, so it only
 * counts when the player holds the IM instrument whose screen session the server
 * already knows about.
 *
 * <p>When the hook did not apply (IM absent, or a build without the handler), the
 * precise limitation is reported by diagnostics and spell auras get no free-play
 * casts — a bare open screen never casts.
 */
public final class ImmersiveMelodiesFreePlay {

    private static volatile boolean hookApplied = false;
    private static volatile String hookDetail = "Immersive Melodies not installed";

    /** Called by the mixin plugin after it applied the free-play hook. */
    public static void markHookApplied() {
        hookApplied = true;
        hookDetail = "server NoteBroadcastRequest hook active";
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

    /** Entry point from the IM free-play note handler (any thread). */
    public static void onNoteBroadcast(Player player) {
        if (!(player instanceof ServerPlayer sp)) return;
        MinecraftServer server = sp.level().getServer();
        if (server == null) return;
        if (server.isSameThread()) {
            ImmersiveMelodiesAuraHandler.onVerifiedFreePlayNote(sp);
        } else {
            server.execute(() -> ImmersiveMelodiesAuraHandler.onVerifiedFreePlayNote(sp));
        }
    }

    private ImmersiveMelodiesFreePlay() {}
}
