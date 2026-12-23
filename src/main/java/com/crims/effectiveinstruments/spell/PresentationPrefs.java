package com.crims.effectiveinstruments.spell;

import com.crims.effectiveinstruments.config.EIClientConfig;
import net.minecraft.server.level.ServerPlayer;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Server-side copy of each player's EI presentation preferences
 * ({@code visuals.particlesMode} / {@code visuals.reducedMotion} from their
 * client config), reported by {@code ClientPresentationC2SPacket}. Used only to
 * limit what native presentation of an <em>EI-originated</em> cast is sent to
 * that player. Unknown players (no packet yet) get full presentation.
 */
public final class PresentationPrefs {

    /** One player's preferences. */
    public record Prefs(EIClientConfig.ParticlesMode particles, boolean reducedMotion, long receivedAtTick) {}

    private static final Prefs DEFAULT = new Prefs(EIClientConfig.ParticlesMode.ALL, false, Long.MIN_VALUE);
    private static final Map<UUID, Prefs> PREFS = new ConcurrentHashMap<>();
    /** Accept at most one update per second per player. */
    static final int MIN_UPDATE_INTERVAL_TICKS = 20;

    public static void accept(ServerPlayer player, int particlesOrdinal, boolean reducedMotion) {
        long now = player.level().getGameTime();
        Prefs prev = PREFS.get(player.getUUID());
        if (prev != null && prev.receivedAtTick() != Long.MIN_VALUE
                && now >= prev.receivedAtTick() && now - prev.receivedAtTick() < MIN_UPDATE_INTERVAL_TICKS) {
            return;
        }
        EIClientConfig.ParticlesMode[] modes = EIClientConfig.ParticlesMode.values();
        EIClientConfig.ParticlesMode mode = particlesOrdinal >= 0 && particlesOrdinal < modes.length
                ? modes[particlesOrdinal] : EIClientConfig.ParticlesMode.ALL;
        PREFS.put(player.getUUID(), new Prefs(mode, reducedMotion, now));
    }

    public static Prefs of(UUID playerId) {
        return PREFS.getOrDefault(playerId, DEFAULT);
    }

    public static void onLogout(UUID playerId) {
        PREFS.remove(playerId);
    }

    private PresentationPrefs() {}
}
