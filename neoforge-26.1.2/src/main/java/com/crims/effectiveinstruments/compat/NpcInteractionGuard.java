package com.crims.effectiveinstruments.compat;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.neoforged.fml.ModList;

import javax.annotation.Nullable;
import java.lang.reflect.Method;
import java.util.Optional;
import java.util.UUID;

/**
 * Purely reflective, zero-dependency state guard for in-world NPC bard controls
 * and autonomous NPC performance. Prevents bard Sneak+Use controls and autonomous
 * instrument playing from firing when the NPC (or interacting player) is
 * restrained/detained in {@code mcacrime}, marked via shared {@code PersistentData}
 * keys ({@value #CRIME_DETAINED_TAG}, {@value #ACTIVITIES_ACTIVE_TAG}), or actively
 * participating in a {@code mcaactivities} session (SE-006 / XM-007).
 */
public final class NpcInteractionGuard {

    /** Shared PersistentData marker published by MCA: Crime when an entity is detained/restrained (XM-007). */
    public static final String CRIME_DETAINED_TAG = "mcacrime:detained";
    /** Shared PersistentData marker published by MCA: Activities when an entity is in an activity (XM-007). */
    public static final String ACTIVITIES_ACTIVE_TAG = "mcaactivities:active";

    private static volatile boolean crimeResolved;
    private static volatile Method crimeRestraints;
    private static volatile Method crimeCustody;
    private static volatile Method crimeDetention;
    private static volatile Method restraintViewRestrained;

    private static volatile boolean activitiesResolved;
    private static volatile Method activitiesApiInActivity;
    private static volatile Method activitiesModRuntime;
    private static volatile Method activitiesRuntimeManager;
    private static volatile Method activitiesManagerInActivity;

    private NpcInteractionGuard() {
    }

    /** Returns {@code true} when bard companion interaction should stand down. */
    public static boolean isBusyOrRestrained(ServerPlayer player, Mob npc) {
        if (player == null || npc == null) return true;
        if (hasSharedBusyOrDetainedMarker(npc) || hasSharedBusyOrDetainedMarker(player)) {
            return true;
        }
        MinecraftServer server = player.level().getServer();
        if (server != null) {
            if (isRestrainedOrDetained(server, npc.getUUID())
                    || isRestrainedOrDetained(server, player.getUUID())) {
                return true;
            }
        }
        return isEntityInActivity(npc.getUUID());
    }

    /**
     * Returns {@code true} when an NPC should pause autonomous instrument performance
     * (dead/removed/sleeping, shared detention/activity PersistentData markers,
     * {@code mcacrime} restraint/custody/detention, or an active {@code mcaactivities} session).
     */
    public static boolean isNpcBusyOrRestrained(@Nullable ServerLevel level, @Nullable LivingEntity npc) {
        if (npc == null || !npc.isAlive() || npc.isRemoved() || npc.isSleeping()) return true;
        if (hasSharedBusyOrDetainedMarker(npc)) return true;
        MinecraftServer server = level != null ? level.getServer() : null;
        if (server != null && isRestrainedOrDetained(server, npc.getUUID())) {
            return true;
        }
        return isEntityInActivity(npc.getUUID());
    }

    /** Returns {@code true} if the entity carries shared crime-detention or activity-active markers. */
    public static boolean hasSharedBusyOrDetainedMarker(@Nullable LivingEntity entity) {
        if (entity == null) return false;
        try {
            return hasSharedMarker(entity.getPersistentData());
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** Pure PersistentData helper for {@link #hasSharedBusyOrDetainedMarker(LivingEntity)} (unit-tested). */
    static boolean hasSharedMarker(@Nullable CompoundTag persistentData) {
        return persistentData != null
                && (persistentData.getBooleanOr(CRIME_DETAINED_TAG, false)
                || persistentData.getBooleanOr(ACTIVITIES_ACTIVE_TAG, false));
    }

    public static boolean isRestrainedOrDetained(MinecraftServer server, UUID entityId) {
        if (server == null || entityId == null) return false;
        ensureCrimeHandles();
        return checkCrimeRestrained(server, entityId, crimeRestraints, restraintViewRestrained, crimeCustody, crimeDetention);
    }

    public static boolean isEntityInActivity(UUID entityId) {
        if (entityId == null) return false;
        ensureActivitiesHandles();
        return checkInActivity(entityId, activitiesApiInActivity, activitiesModRuntime,
                activitiesRuntimeManager, activitiesManagerInActivity);
    }

    static boolean checkCrimeRestrained(MinecraftServer server, UUID entityId,
                                        Method restraintsMethod, Method restrainedMethod,
                                        Method custodyMethod, Method detentionMethod) {
        try {
            if (restraintsMethod != null && restrainedMethod != null) {
                Object opt = restraintsMethod.invoke(null, server, entityId);
                if (opt instanceof Optional<?> o && o.isPresent()) {
                    Object res = restrainedMethod.invoke(o.get());
                    if (Boolean.TRUE.equals(res)) return true;
                }
            }
            if (custodyMethod != null) {
                Object opt = custodyMethod.invoke(null, server, entityId);
                if (opt instanceof Optional<?> o && o.isPresent()) return true;
            }
            if (detentionMethod != null) {
                Object opt = detentionMethod.invoke(null, server, entityId);
                if (opt instanceof Optional<?> o && o.isPresent()) return true;
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    static boolean checkInActivity(UUID entityId, Method apiInActivity,
                                   Method modRuntime, Method runtimeManager, Method managerInActivity) {
        try {
            if (apiInActivity != null) {
                return Boolean.TRUE.equals(apiInActivity.invoke(null, entityId));
            }
            if (modRuntime != null && runtimeManager != null && managerInActivity != null) {
                Object rt = modRuntime.invoke(null);
                if (rt != null) {
                    Object mgr = runtimeManager.invoke(rt);
                    if (mgr != null) {
                        return Boolean.TRUE.equals(managerInActivity.invoke(mgr, entityId));
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    private static void ensureCrimeHandles() {
        if (crimeResolved) return;
        synchronized (NpcInteractionGuard.class) {
            if (crimeResolved) return;
            ModList mods = ModList.get();
            if (mods == null) return;
            crimeResolved = true;
            if (!mods.isLoaded("mcacrime")) return;
            try {
                ClassLoader loader = NpcInteractionGuard.class.getClassLoader();
                Class<?> api = Class.forName("dev.otectus.mcacrime.api.McaCrimeApi", false, loader);
                Class<?> view = Class.forName("dev.otectus.mcacrime.api.model.RestraintView", false, loader);
                crimeRestraints = api.getMethod("restraints", MinecraftServer.class, UUID.class);
                restraintViewRestrained = view.getMethod("restrained");
                crimeCustody = api.getMethod("custody", MinecraftServer.class, UUID.class);
                crimeDetention = api.getMethod("detention", MinecraftServer.class, UUID.class);
            } catch (Throwable ignored) {
                crimeRestraints = null;
                restraintViewRestrained = null;
                crimeCustody = null;
                crimeDetention = null;
            }
        }
    }

    private static void ensureActivitiesHandles() {
        if (activitiesResolved) return;
        synchronized (NpcInteractionGuard.class) {
            if (activitiesResolved) return;
            ModList mods = ModList.get();
            if (mods == null) return;
            activitiesResolved = true;
            if (!mods.isLoaded("mcaactivities")) return;
            ClassLoader loader = NpcInteractionGuard.class.getClassLoader();
            try {
                Class<?> api = Class.forName("dev.otectus.mcaactivities.api.McaActivitiesApi", false, loader);
                activitiesApiInActivity = api.getMethod("isEntityInActivity", UUID.class);
                return;
            } catch (Throwable ignored) {
                activitiesApiInActivity = null;
            }
            try {
                Class<?> mod = Class.forName("dev.otectus.mcaactivities.McaActivitiesMod", false, loader);
                Method rtMethod = mod.getMethod("runtime");
                Method mgrMethod = rtMethod.getReturnType().getMethod("activityManager");
                Method inActMethod = mgrMethod.getReturnType().getMethod("isEntityInActivity", UUID.class);
                activitiesModRuntime = rtMethod;
                activitiesRuntimeManager = mgrMethod;
                activitiesManagerInActivity = inActMethod;
            } catch (Throwable ignored) {
                activitiesModRuntime = null;
                activitiesRuntimeManager = null;
                activitiesManagerInActivity = null;
            }
        }
    }
}
