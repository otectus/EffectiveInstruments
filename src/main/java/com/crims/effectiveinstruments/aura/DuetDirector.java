package com.crims.effectiveinstruments.aura;

import com.crims.effectiveinstruments.compat.immersivemelodies.ImmersiveMelodiesAuraHandler;
import com.crims.effectiveinstruments.config.EIServerConfig;
import com.crims.effectiveinstruments.network.EIPacketHandler;
import com.crims.effectiveinstruments.network.packet.DuetCueS2CPacket;
import com.crims.effectiveinstruments.util.GameClock;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 1.7.0 (handoff §8D): duets and ensembles. Every second, performers in one level
 * that are <em>both</em> actively playing a support (positive) aura right now,
 * within {@code duets.range} of each other and not in combat, form a group; each
 * group gets one shared cue per {@code duets.cueCooldownTicks}. Purely cosmetic:
 * potion strength, target caps and durability are untouched. A duet ends at once
 * when a member practises (aura Off), goes silent, walks away or fights — it simply
 * stops qualifying. Server thread only.
 */
public final class DuetDirector {

    private static final Map<String, Long> LAST_CUE = new HashMap<>();

    /** One qualifying performer. */
    record Member(UUID id, Vec3 pos, int color) {}

    public static void tick(ServerLevel level) {
        if (level.getGameTime() % 20 != 0) return;
        if (!EIServerConfig.safe(EIServerConfig.DUETS_ENABLED, Boolean.TRUE)) return;
        if (!EIServerConfig.aurasEnabledSafe()) return;
        long now = level.getGameTime();
        List<Member> members = collect(level, now);
        if (members.size() < 2) return;
        double range = EIServerConfig.safe(EIServerConfig.DUETS_RANGE, 8);
        for (List<Member> group : groups(members, range)) {
            List<String> ids = new ArrayList<>();
            for (Member m : group) ids.add(m.id().toString());
            java.util.Collections.sort(ids);
            String key = level.dimension().location() + "|" + String.join(",", ids);
            Long last = LAST_CUE.get(key);
            int cooldown = EIServerConfig.safe(EIServerConfig.DUETS_CUE_COOLDOWN_TICKS, 200);
            if (GameClock.within(now, last == null ? GameClock.NEVER : last, cooldown)) continue;
            LAST_CUE.put(key, now);
            List<Vec3> positions = new ArrayList<>();
            int r = 0, g = 0, b = 0;
            for (Member m : group) {
                positions.add(m.pos());
                r += (m.color() >> 16) & 0xFF;
                g += (m.color() >> 8) & 0xFF;
                b += m.color() & 0xFF;
            }
            int n = group.size();
            int color = ((r / n) << 16) | ((g / n) << 8) | (b / n);
            Vec3 c = positions.get(0);
            EIPacketHandler.CHANNEL.send(PacketDistributor.NEAR.with(() ->
                            new PacketDistributor.TargetPoint(c.x, c.y, c.z, 48, level.dimension())),
                    new DuetCueS2CPacket(positions, color, EIServerConfig.safe(EIServerConfig.DUETS_SOUND, Boolean.TRUE)));
        }
        if (LAST_CUE.size() > 512) LAST_CUE.values().removeIf(t -> now - t > 6000 || now < t);
    }

    private static List<Member> collect(ServerLevel level, long now) {
        List<Member> out = new ArrayList<>();
        Set<UUID> seen = new HashSet<>();
        for (UUID id : AuraManager.activePerformerIds()) {
            Entity e = level.getEntity(id);
            if (!(e instanceof LivingEntity living) || !living.isAlive()) continue;
            if (!AuraManager.isActive(id, now) || inCombat(living, now)) continue;
            AuraManager.PlayerAuraState s = AuraManager.getState(id);
            AuraPreset p = s == null ? null : s.getSelectedAura();
            if (p == null || p.isOffensive()) continue;
            if (seen.add(id)) out.add(new Member(id, living.position().add(0, living.getBbHeight() * 0.8, 0), p.color()));
        }
        for (ServerPlayer player : level.players()) addMobile(out, seen, player, now);
        for (UUID id : ImmersiveMelodiesAuraHandler.activeMobileNpcIds()) {
            Entity e = level.getEntity(id);
            if (e instanceof LivingEntity living) addMobile(out, seen, living, now);
        }
        return out;
    }

    private static void addMobile(List<Member> out, Set<UUID> seen, LivingEntity living, long now) {
        if (seen.contains(living.getUUID()) || inCombat(living, now)) return;
        ImmersiveMelodiesAuraHandler.Status st = ImmersiveMelodiesAuraHandler.status(living.getUUID());
        if (st == null || st.auraId() == null || st.suppressed()) return;
        if (!GameClock.within(now, st.lastActiveTick(), 40)) return;
        AuraPreset p = AuraRegistry.getById(st.auraId()).orElse(null);
        if (p == null || p.isOffensive()) return;
        seen.add(living.getUUID());
        out.add(new Member(living.getUUID(), living.position().add(0, living.getBbHeight() * 0.8, 0), p.color()));
    }

    private static boolean inCombat(LivingEntity e, long now) {
        if (e instanceof Mob mob && mob.getTarget() != null) return true;
        return e.getLastHurtByMob() != null && e.tickCount - e.getLastHurtByMobTimestamp() < 100;
    }

    /** Connected groups of members within range (single-link). Package-private for tests. */
    static List<List<Member>> groups(Collection<Member> members, double range) {
        List<Member> list = new ArrayList<>(members);
        int n = list.size();
        int[] parent = new int[n];
        for (int i = 0; i < n; i++) parent[i] = i;
        double r2 = range * range;
        for (int i = 0; i < n; i++) {
            for (int j = i + 1; j < n; j++) {
                if (list.get(i).pos().distanceToSqr(list.get(j).pos()) <= r2) union(parent, i, j);
            }
        }
        Map<Integer, List<Member>> byRoot = new HashMap<>();
        for (int i = 0; i < n; i++) byRoot.computeIfAbsent(find(parent, i), k -> new ArrayList<>()).add(list.get(i));
        List<List<Member>> out = new ArrayList<>();
        for (List<Member> g : byRoot.values()) if (g.size() >= 2) out.add(g);
        return out;
    }

    private static int find(int[] p, int i) {
        while (p[i] != i) {
            p[i] = p[p[i]];
            i = p[i];
        }
        return i;
    }

    private static void union(int[] p, int a, int b) {
        int ra = find(p, a), rb = find(p, b);
        if (ra != rb) p[ra] = rb;
    }

    public static void clear() {
        LAST_CUE.clear();
    }

    private DuetDirector() {}
}
