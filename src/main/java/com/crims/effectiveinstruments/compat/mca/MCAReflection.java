package com.crims.effectiveinstruments.compat.mca;

import com.crims.effectiveinstruments.EffectiveInstrumentsMod;
import net.minecraft.world.entity.LivingEntity;

import javax.annotation.Nullable;
import java.util.Optional;
import java.util.UUID;

/**
 * MCA Reborn reflection helper. The relationship oracle is the static
 * {@code EntityRelationship.of(Entity)} method returning
 * {@code Optional<EntityRelationship>} (verified vs 1.20.1 branch).
 *
 * <p>For Phase 4 we treat the spouse UUID as the "owner" so a player's
 * positive aura applies to their married MCA villager via the standard
 * owner-match path in {@link com.crims.effectiveinstruments.performer.OwnerResolver}.
 * The MCA villager has no inherent owner UUID — the marriage relationship is
 * the relationship oracle.
 */
final class MCAReflection {

    // 1.7.1: MCA 7.7+ moved from net.mca / forge.net.mca to net.conczin.mca / forge.net.conczin.mca.
    // Probe conczin-prefixed names first, then keep legacy net.mca paths for 7.0-7.6 compatibility.
    static final String[] VILLAGER_MCA_FQN_CANDIDATES = {
            "forge.net.conczin.mca.entity.VillagerEntityMCA",
            "net.conczin.mca.entity.VillagerEntityMCA",
            "forge.net.mca.entity.VillagerEntityMCA",
            "net.mca.entity.VillagerEntityMCA"
    };
    static final String[] ZOMBIE_VILLAGER_MCA_FQN_CANDIDATES = {
            "forge.net.conczin.mca.entity.ZombieVillagerEntityMCA",
            "net.conczin.mca.entity.ZombieVillagerEntityMCA",
            "forge.net.mca.entity.ZombieVillagerEntityMCA",
            "net.mca.entity.ZombieVillagerEntityMCA"
    };
    static final String[] ENTITY_RELATIONSHIP_FQN_CANDIDATES = {
            "forge.net.conczin.mca.entity.ai.relationship.EntityRelationship",
            "net.conczin.mca.entity.ai.relationship.EntityRelationship",
            "forge.net.mca.entity.ai.relationship.EntityRelationship",
            "net.mca.entity.ai.relationship.EntityRelationship"
    };

    @Nullable private static volatile Class<?> villagerClass;
    @Nullable private static volatile Class<?> zombieClass;
    @Nullable private static volatile Class<?> relationshipClass;
    @Nullable private static volatile java.lang.reflect.Method relationshipOfMethod;
    @Nullable private static volatile java.lang.reflect.Method getPartnerUuidMethod;
    @Nullable private static volatile java.lang.reflect.Method isHostileMethod;
    @Nullable private static volatile java.lang.reflect.Method getVillagerBrainMethod;
    @Nullable private static volatile java.lang.reflect.Method isPanickingMethod;
    @Nullable private static volatile java.lang.reflect.Method getCurrentJobMethod;
    private static volatile boolean resolved = false;

    static synchronized boolean tryResolve() {
        if (resolved) return villagerClass != null;
        resolved = true;
        villagerClass = firstLoadable(VILLAGER_MCA_FQN_CANDIDATES);
        if (villagerClass == null) return false;
        zombieClass = firstLoadable(ZOMBIE_VILLAGER_MCA_FQN_CANDIDATES);
        relationshipClass = firstLoadable(ENTITY_RELATIONSHIP_FQN_CANDIDATES);
        if (relationshipClass != null) {
            try {
                relationshipOfMethod = relationshipClass.getDeclaredMethod("of",
                        Class.forName("net.minecraft.world.entity.Entity"));
                relationshipOfMethod.setAccessible(true);
                getPartnerUuidMethod = relationshipClass.getMethod("getPartnerUUID");
                getPartnerUuidMethod.setAccessible(true);
            } catch (Throwable t) {
                EffectiveInstrumentsMod.LOGGER.warn(
                        "EI MCA adapter: EntityRelationship method lookup failed: {}", t.getMessage());
            }
        }
        try {
            isHostileMethod = villagerClass.getMethod("isHostile");
            isHostileMethod.setAccessible(true);
        } catch (Throwable ignored) {
            isHostileMethod = null;
        }
        try {
            getVillagerBrainMethod = villagerClass.getMethod("getVillagerBrain");
            getVillagerBrainMethod.setAccessible(true);
            Class<?> brainClass = getVillagerBrainMethod.getReturnType();
            try {
                isPanickingMethod = brainClass.getMethod("isPanicking");
                isPanickingMethod.setAccessible(true);
            } catch (Throwable ignored) {
                isPanickingMethod = null;
            }
            try {
                getCurrentJobMethod = brainClass.getMethod("getCurrentJob");
                getCurrentJobMethod.setAccessible(true);
            } catch (Throwable ignored) {
                getCurrentJobMethod = null;
            }
        } catch (Throwable ignored) {
            getVillagerBrainMethod = null;
            isPanickingMethod = null;
            getCurrentJobMethod = null;
        }
        EffectiveInstrumentsMod.LOGGER.info(
                "EI MCA adapter resolved: villager={} zombieVillager={} relationship={} partnerUuid={} hostile={} brain={}",
                villagerClass != null, zombieClass != null,
                relationshipClass != null, getPartnerUuidMethod != null,
                isHostileMethod != null, getVillagerBrainMethod != null);
        return true;
    }

    @Nullable
    private static Class<?> firstLoadable(String[] candidates) {
        for (String fqn : candidates) {
            try { return Class.forName(fqn); }
            catch (ClassNotFoundException ignored) {}
        }
        return null;
    }

    /**
     * Living MCA villagers only — explicitly excludes {@code ZombieVillagerEntityMCA},
     * vanilla {@code ZombieVillager}, and any {@code Enemy} (SE-005).
     */
    static boolean isMcaVillager(@Nullable LivingEntity e) {
        if (e == null || isMcaZombieVillager(e)) return false;
        if (e instanceof net.minecraft.world.entity.monster.Enemy) return false;
        return isMcaVillagerInstance(villagerClass, zombieClass, e);
    }

    /** True for infected/undead MCA zombie villagers (used only for exclusion and death cleanup). */
    static boolean isMcaZombieVillager(@Nullable LivingEntity e) {
        if (e == null) return false;
        return (zombieClass != null && zombieClass.isInstance(e))
                || e instanceof net.minecraft.world.entity.monster.ZombieVillager;
    }

    /** Pure class-matching helper for {@link #isMcaVillager(LivingEntity)} (unit-tested directly). */
    static boolean isMcaVillagerInstance(@Nullable Class<?> vClass, @Nullable Class<?> zClass, @Nullable Object candidate) {
        if (candidate == null) return false;
        if (zClass != null && zClass.isInstance(candidate)) return false;
        return vClass != null && vClass.isInstance(candidate);
    }

    /**
     * True for zombie villagers, {@code Enemy} mobs, or hostile MCA villagers
     * (outlaws/bandits/cultists where {@code VillagerEntityMCA#isHostile()} returns true).
     */
    static boolean isHostileMcaVillager(@Nullable LivingEntity e) {
        if (e == null) return false;
        if (isMcaZombieVillager(e) || e instanceof net.minecraft.world.entity.monster.Enemy) return true;
        if (isHostileMethod != null && villagerClass != null && villagerClass.isInstance(e)) {
            try {
                return Boolean.TRUE.equals(isHostileMethod.invoke(e));
            } catch (Throwable ignored) {}
        }
        return false;
    }

    /**
     * Combat / busy-state veto for MCA villagers (Tier-1 promotion in 1.6.0 hotfix #5).
     * Honors target acquired, recent damage, sleeping (vanilla AbstractVillager),
     * trading (vanilla Villager), hostile MCA raiders, and MCA brain panic/active chore state.
     */
    static boolean isInCombatState(LivingEntity villager) {
        if (isHostileMcaVillager(villager)) return true;
        if (villager.getLastHurtByMob() != null) return true;
        if (villager instanceof net.minecraft.world.entity.Mob mob) {
            if (mob.getTarget() != null) return true;
            if (mob.isAggressive()) return true;
        }
        if (villager instanceof net.minecraft.world.entity.npc.AbstractVillager av && av.isSleeping()) return true;
        if (villager instanceof net.minecraft.world.entity.npc.Villager v && v.isTrading()) return true;
        if (isPanickingOrBusyWithChore(villager)) return true;
        return false;
    }

    private static boolean isPanickingOrBusyWithChore(LivingEntity villager) {
        if (getVillagerBrainMethod == null || villagerClass == null || !villagerClass.isInstance(villager)) {
            return false;
        }
        try {
            Object brain = getVillagerBrainMethod.invoke(villager);
            if (brain == null) return false;
            if (isPanickingMethod != null && Boolean.TRUE.equals(isPanickingMethod.invoke(brain))) {
                return true;
            }
            if (getCurrentJobMethod != null && isBusyChoreObject(getCurrentJobMethod.invoke(brain))) {
                return true;
            }
        } catch (Throwable ignored) {}
        return false;
    }

    /** Pure helper interpreting MCA's {@code Chore} enum result (unit-tested directly). */
    static boolean isBusyChoreObject(@Nullable Object chore) {
        if (chore == null) return false;
        String name = chore instanceof Enum<?> en ? en.name() : chore.toString();
        return !name.isEmpty() && !"NONE".equalsIgnoreCase(name);
    }

    /**
     * Spouse UUID per {@code EntityRelationship.of(villager).getPartnerUUID()}.
     * Returns empty for unmarried villagers, zombie villagers, hostile MCA raiders,
     * or when MCA isn't loaded.
     */
    static Optional<UUID> spouseUuid(LivingEntity villager) {
        if (!isMcaVillager(villager) || isHostileMcaVillager(villager)) return Optional.empty();
        if (relationshipOfMethod == null || getPartnerUuidMethod == null) return Optional.empty();
        try {
            Object opt = relationshipOfMethod.invoke(null, villager); // static method
            if (!(opt instanceof Optional<?> o) || o.isEmpty()) return Optional.empty();
            Object rel = o.get();
            Object partnerOpt = getPartnerUuidMethod.invoke(rel);
            if (partnerOpt instanceof Optional<?> po && po.isPresent() && po.get() instanceof UUID u) {
                return Optional.of(u);
            }
            if (partnerOpt instanceof UUID u) return Optional.of(u);
        } catch (Throwable ignored) {}
        return Optional.empty();
    }

    private MCAReflection() {}
}
