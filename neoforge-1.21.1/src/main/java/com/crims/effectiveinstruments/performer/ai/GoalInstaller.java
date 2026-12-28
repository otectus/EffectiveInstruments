package com.crims.effectiveinstruments.performer.ai;

import com.crims.effectiveinstruments.config.EIServerConfig;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.WrappedGoal;

import java.util.Iterator;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * 1.7.0 (handoff §5.2): idempotent installation of the Effective Instruments goal.
 * A host receives at most one {@link PlayInstrumentGoal}, however often it rejoins
 * a level, and a host that rebuilds its goal selector while loaded (Easy NPC
 * profession swap, Recruits reconfiguration) gets exactly one goal back from a
 * bounded scheduled check (every {@code 10 × npcs.performerScanIntervalTicks}
 * ticks, only over hosts that had one installed). Server thread only.
 */
public final class GoalInstaller {

    private record Host(int priority, Supplier<? extends PlayInstrumentGoal> factory) {}

    private static final Map<UUID, Host> HOSTS = new ConcurrentHashMap<>();

    /** Install the goal unless the host already has one. Returns true when a goal was added. */
    public static boolean ensure(Mob mob, int priority, Supplier<? extends PlayInstrumentGoal> factory) {
        HOSTS.put(mob.getUUID(), new Host(priority, factory));
        if (hasGoal(mob)) return false;
        mob.goalSelector.addGoal(priority, factory.get());
        return true;
    }

    public static boolean hasGoal(Mob mob) {
        for (WrappedGoal g : mob.goalSelector.getAvailableGoals()) {
            if (g.getGoal() instanceof PlayInstrumentGoal) return true;
        }
        return false;
    }

    /** Count of installed EI goals on a host (diagnostics; should be 0 or 1). */
    public static int goalCount(Mob mob) {
        int n = 0;
        for (WrappedGoal g : mob.goalSelector.getAvailableGoals()) {
            if (g.getGoal() instanceof PlayInstrumentGoal) n++;
        }
        return n;
    }

    /** Bounded re-check of known hosts in one level. */
    public static void sweep(ServerLevel level) {
        int interval = 10 * EIServerConfig.safe(EIServerConfig.NPCS_PERFORMER_SCAN_INTERVAL_TICKS, 20);
        if (level.getGameTime() % interval != 0 || HOSTS.isEmpty()) return;
        for (Iterator<Map.Entry<UUID, Host>> it = HOSTS.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<UUID, Host> e = it.next();
            Entity entity = level.getEntity(e.getKey());
            if (entity == null) continue; // maybe in another level
            if (!(entity instanceof Mob mob) || !mob.isAlive()) {
                it.remove();
                continue;
            }
            if (!hasGoal(mob)) mob.goalSelector.addGoal(e.getValue().priority(), e.getValue().factory().get());
        }
    }

    public static void forget(UUID id) {
        HOSTS.remove(id);
    }

    /** Snapshot of known NPC performer host UUIDs (bounded discovery without world entity scans). */
    public static java.util.Set<UUID> knownHostIds() {
        return java.util.Set.copyOf(HOSTS.keySet());
    }

    public static void clear() {
        HOSTS.clear();
    }

    private GoalInstaller() {}
}
