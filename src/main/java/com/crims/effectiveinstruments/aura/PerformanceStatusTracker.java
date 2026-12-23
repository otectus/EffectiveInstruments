package com.crims.effectiveinstruments.aura;

import com.crims.effectiveinstruments.compat.immersivemelodies.ImmersiveMelodiesAuraHandler;
import com.crims.effectiveinstruments.config.EIServerConfig;
import com.crims.effectiveinstruments.durability.InstrumentDurability;
import com.crims.effectiveinstruments.network.EIPacketHandler;
import com.crims.effectiveinstruments.network.packet.PerformanceStatusS2CPacket;
import com.crims.effectiveinstruments.network.packet.PerformanceStatusS2CPacket.Phase;
import com.crims.effectiveinstruments.util.GameClock;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

import javax.annotation.Nullable;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 1.7.0 (handoff §8A): computes each player's own performance status — practising,
 * waiting for notes (with progress toward the threshold), active (with the number
 * of targets actually affected), suppressed mobile playback, broken instrument,
 * disabled — and sends it only when it changes (checked every 5 ticks). Also backs
 * {@code /effectiveinstruments status} for ordinary players. Server thread only.
 */
public final class PerformanceStatusTracker {

    private static final Map<UUID, PerformanceStatusS2CPacket> LAST = new HashMap<>();

    public static void tick(ServerLevel level) {
        if (level.getGameTime() % 5 != 0) return;
        for (ServerPlayer player : level.players()) {
            PerformanceStatusS2CPacket now = compute(player);
            PerformanceStatusS2CPacket last = LAST.get(player.getUUID());
            if (now.phase == Phase.IDLE && last == null) continue;
            if (now.sameAs(last)) continue;
            if (now.phase == Phase.IDLE) LAST.remove(player.getUUID());
            else LAST.put(player.getUUID(), now);
            EIPacketHandler.sendToPlayer(now, player);
        }
    }

    /** The player's current status (also used by the status command). */
    public static PerformanceStatusS2CPacket compute(ServerPlayer player) {
        long now = player.level().getGameTime();
        boolean enabled = EIServerConfig.aurasEnabledSafe();
        int threshold = EIServerConfig.safe(EIServerConfig.NOTE_THRESHOLD_MIN, 1);

        AuraManager.PlayerAuraState s = AuraManager.getState(player.getUUID());
        if (s != null && s.getSession() != null) {
            InstrumentSession session = s.getSession();
            ResourceLocation inst = session.instrumentId();
            String aura = s.getActiveAuraId();
            boolean offensive = aura != null && AuraRegistry.getById(aura).map(AuraPreset::isOffensive).orElse(false);
            int notes = s.notesInWindow(now);
            if (!enabled) return new PerformanceStatusS2CPacket(Phase.DISABLED, false, inst, aura, offensive, notes, threshold, 0);
            if (session.hand() != null) {
                ItemStack stack = player.getItemInHand(session.hand());
                if (InstrumentDurability.isBroken(stack)) {
                    return new PerformanceStatusS2CPacket(Phase.BROKEN, false, inst, aura, offensive, notes, threshold, 0);
                }
            }
            if (s.getMode() == SelectionMode.OFF) {
                return new PerformanceStatusS2CPacket(Phase.PRACTICE, false, inst, null, false, notes, threshold, 0);
            }
            if (aura == null) return new PerformanceStatusS2CPacket(Phase.NO_AURA, false, inst, null, false, notes, threshold, 0);
            if (s.isActive(now)) {
                return new PerformanceStatusS2CPacket(Phase.ACTIVE, false, inst, aura, offensive, notes, threshold,
                        EffectLedger.activeTargetCount(player.getUUID(), now));
            }
            if (s.isInstrumentOpen() || GameClock.within(now, s.lastNoteTick(), AuraManager.noteWindow() + 1L)) {
                return new PerformanceStatusS2CPacket(Phase.WAITING, false, inst, aura, offensive, notes, threshold, 0);
            }
        }

        ImmersiveMelodiesAuraHandler.Status m = ImmersiveMelodiesAuraHandler.status(player.getUUID());
        if (m != null && (m.screenOpen() || m.auraId() != null)) {
            ResourceLocation inst = m.instrumentId();
            if (!enabled) return new PerformanceStatusS2CPacket(Phase.DISABLED, true, inst, m.auraId(), false, 0, 0, 0);
            if (m.suppressed()) return new PerformanceStatusS2CPacket(Phase.SUPPRESSED, true, inst, m.auraId(), false, 0, 0, 0);
            AuraSelections.Choice choice = AuraSelections.get(player.getServer()).get(player.getUUID(), BuffTier.MOBILE, inst);
            if (choice.mode() == SelectionMode.OFF) {
                return new PerformanceStatusS2CPacket(Phase.PRACTICE, true, inst, null, false, 0, 0, 0);
            }
            if (m.auraId() != null) {
                boolean offensive = AuraRegistry.getById(m.auraId()).map(AuraPreset::isOffensive).orElse(false);
                return new PerformanceStatusS2CPacket(Phase.ACTIVE, true, inst, m.auraId(), offensive, 0, 0, m.targets());
            }
            String def = inst == null ? null : AuraRegistry.resolveChoice(BuffTier.MOBILE, inst, choice).auraId();
            return new PerformanceStatusS2CPacket(def == null ? Phase.NO_AURA : Phase.WAITING, true, inst, def, false, 0, 0, 0);
        }
        return new PerformanceStatusS2CPacket(Phase.IDLE, false, null, null, false, 0, threshold, 0);
    }

    public static void forget(UUID player) {
        LAST.remove(player);
    }

    public static void clear() {
        LAST.clear();
    }

    @Nullable
    static PerformanceStatusS2CPacket last(UUID player) {
        return LAST.get(player);
    }

    private PerformanceStatusTracker() {}
}
