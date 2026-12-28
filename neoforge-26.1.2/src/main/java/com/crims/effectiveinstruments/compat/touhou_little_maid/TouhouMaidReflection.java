package com.crims.effectiveinstruments.compat.touhou_little_maid;

import com.crims.effectiveinstruments.EffectiveInstrumentsMod;
import net.minecraft.world.entity.LivingEntity;

import javax.annotation.Nullable;
import java.lang.reflect.Method;
import java.util.Locale;

/**
 * Touhou Little Maid reflection helper. Uses plain {@link Class#forName} and
 * {@link Method#invoke} (no {@code MethodHandles.Lookup}) for cross-classloader
 * safety.
 */
final class TouhouMaidReflection {

    static final String ENTITY_MAID_FQN = "com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid";
    static final String IMAID_TASK_FQN  = "com.github.tartaricacid.touhoulittlemaid.api.task.IMaidTask";

    @Nullable private static volatile Class<?> maidClass;
    @Nullable private static volatile Method getTaskMethod;
    @Nullable private static volatile Method taskGetUidMethod;
    private static volatile boolean resolved = false;

    static synchronized boolean tryResolve() {
        if (resolved) return maidClass != null;
        resolved = true;
        ClassLoader cl = TouhouMaidReflection.class.getClassLoader();
        try {
            maidClass = Class.forName(ENTITY_MAID_FQN, false, cl);
        } catch (ClassNotFoundException | LinkageError e) {
            maidClass = null;
            return false;
        }
        getTaskMethod = findNoArgMethod(maidClass, "getTask");
        try {
            Class<?> taskInterface = Class.forName(IMAID_TASK_FQN, false, cl);
            Method m = taskInterface.getMethod("getUid");
            m.setAccessible(true);
            taskGetUidMethod = m;
        } catch (ReflectiveOperationException | LinkageError e) {
            taskGetUidMethod = null;
        }
        EffectiveInstrumentsMod.LOGGER.info(
                "EI Touhou Little Maid adapter resolved: getTask={} taskGetUid={}",
                getTaskMethod != null, taskGetUidMethod != null);
        return true;
    }

    static boolean isMaid(LivingEntity e) {
        return maidClass != null && maidClass.isInstance(e);
    }

    /** Combat-state veto. */
    static boolean isInCombatState(LivingEntity maid) {
        LivingEntity hurtBy = maid.getLastHurtByMob();
        if (hurtBy != null && hurtBy.isAlive() && maid.tickCount - maid.getLastHurtByMobTimestamp() < 100) {
            return true;
        }
        if (maid instanceof net.minecraft.world.entity.Mob mob) {
            if (mob.getTarget() != null && mob.getTarget().isAlive()) return true;
            if (mob.isAggressive()) return true;
        }
        String taskId = readTaskUid(maid);
        if (taskId != null) {
            String lower = taskId.toLowerCase(Locale.ROOT);
            if (lower.contains("attack") || lower.contains("combat") || lower.contains("guard")) {
                return true;
            }
        }
        return false;
    }

    @Nullable
    private static String readTaskUid(LivingEntity maid) {
        Method getTask = getTaskMethod;
        Method getUid = taskGetUidMethod;
        if (getTask == null || getUid == null) return null;
        try {
            Object task = getTask.invoke(maid);
            if (task == null) return null;
            Object uid = getUid.invoke(task);
            return uid == null ? null : uid.toString();
        } catch (Throwable t) {
            return null;
        }
    }

    @Nullable
    private static Method findNoArgMethod(Class<?> declaringClass, String name) {
        Class<?> c = declaringClass;
        while (c != null && c != Object.class) {
            try {
                Method m = c.getDeclaredMethod(name);
                m.setAccessible(true);
                return m;
            } catch (NoSuchMethodException nsme) {
                c = c.getSuperclass();
            } catch (SecurityException se) {
                return null;
            }
        }
        return null;
    }

    private TouhouMaidReflection() {}
}
