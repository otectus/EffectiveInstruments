package com.crims.effectiveinstruments.aura;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.ToDoubleFunction;

/**
 * Pure target-eligibility rules shared by every aura path (legacy effects and
 * native spells, stationary and mobile, players and NPCs). The Minecraft-facing
 * {@link AuraTargetResolver} gathers the {@link Facts}; this class decides.
 *
 * <p>Order of evaluation (1.7.0):
 * <ol>
 *   <li>Physical validity: alive, same loaded dimension, not a spectator.</li>
 *   <li>Genuine ignore: the {@code ignore} tag / {@code IGNORE} adapter hint
 *       excludes the entity from <em>both</em> polarities (pre-1.7.0 it was
 *       bucketed as a hostile mob and could still be attacked).</li>
 *   <li>Offensive protection: self, the performer's owner, its own pets/summons and
 *       allied NPCs ({@link EntityCategory#MUSICIAN}/{@link EntityCategory#OWN_PET}),
 *       scoreboard teammates with friendly fire off, other players (and their pets)
 *       when server PvP is off, and summons whose ownership cannot be resolved.</li>
 *   <li>The existing per-tier/per-polarity category profile.</li>
 * </ol>
 * Category inclusion is permission to consider a target, never proof that an
 * enemy is a friend; native physical constraints (line of sight, shape, ground,
 * immunity tags) are applied by the caller on top.
 */
public final class TargetPolicy {

    /** Why a candidate was excluded, or {@link #NONE}. */
    public enum Exclusion {
        NONE,
        DEAD,
        SPECTATOR,
        OTHER_DIMENSION,
        IGNORED,
        SELF_PROTECTED,
        OWNER_PROTECTED,
        ALLY_PROTECTED,
        TEAM_PROTECTED,
        PVP_DISABLED,
        OWNER_UNRESOLVED,
        CATEGORY_DISABLED,
        OUT_OF_RANGE
    }

    /**
     * Everything the policy needs to know about one candidate.
     *
     * @param self                  the candidate is the performer itself
     * @param alive                 {@code isAlive()}
     * @param spectator             {@code isSpectator()}
     * @param sameLevel             candidate and performer share a level
     * @param category              classifier result ({@link EntityCategory#IGNORED} for ignore)
     * @param candidateIsPlayer     candidate is a player
     * @param candidateOwnedByPlayer candidate is owned by a player (other than the performer side)
     * @param performerPlayerSide   performer is a player or acts for an owning player
     * @param pvpAllowed            server PvP setting
     * @param teamProtected         performer side and candidate are scoreboard allies with friendly fire off
     * @param ownershipUnresolved   candidate is a summon whose owner is known to exist but cannot be resolved
     */
    public record Facts(boolean self, boolean alive, boolean spectator, boolean sameLevel,
                        EntityCategory category, boolean candidateIsPlayer, boolean candidateOwnedByPlayer,
                        boolean performerPlayerSide, boolean pvpAllowed, boolean teamProtected,
                        boolean ownershipUnresolved) {}

    /** Decision for one candidate. */
    public record Decision(boolean admitted, EntityCategory category, Exclusion exclusion) {
        static Decision admit(EntityCategory c) {
            return new Decision(true, c, Exclusion.NONE);
        }

        static Decision exclude(EntityCategory c, Exclusion why) {
            return new Decision(false, c, why);
        }
    }

    public static Decision decide(Facts f, boolean offensive, Set<EntityCategory> allowedCategories) {
        EntityCategory c = f.category();
        if (f.self()) {
            return offensive ? Decision.exclude(EntityCategory.MUSICIAN, Exclusion.SELF_PROTECTED)
                    : Decision.admit(EntityCategory.MUSICIAN);
        }
        if (!f.alive()) return Decision.exclude(c, Exclusion.DEAD);
        if (!f.sameLevel()) return Decision.exclude(c, Exclusion.OTHER_DIMENSION);
        if (f.spectator()) return Decision.exclude(c, Exclusion.SPECTATOR);
        if (c == EntityCategory.IGNORED) return Decision.exclude(c, Exclusion.IGNORED);

        if (offensive) {
            if (c == EntityCategory.MUSICIAN) return Decision.exclude(c, Exclusion.OWNER_PROTECTED);
            if (c == EntityCategory.OWN_PET) return Decision.exclude(c, Exclusion.ALLY_PROTECTED);
            if (f.ownershipUnresolved()) return Decision.exclude(c, Exclusion.OWNER_UNRESOLVED);
            if (f.teamProtected()) return Decision.exclude(c, Exclusion.TEAM_PROTECTED);
            if (!f.pvpAllowed() && f.performerPlayerSide()
                    && (f.candidateIsPlayer() || f.candidateOwnedByPlayer())) {
                return Decision.exclude(c, Exclusion.PVP_DISABLED);
            }
        } else if (c == EntityCategory.MUSICIAN || c == EntityCategory.OWN_PET) {
            return Decision.admit(c);
        }
        return allowedCategories.contains(c) ? Decision.admit(c) : Decision.exclude(c, Exclusion.CATEGORY_DISABLED);
    }

    /**
     * Priority order + cap. Category order is {@link EntityCategory} declaration order
     * (musician, own pets, other players, ... hostile), ties broken by distance and then
     * UUID so the same scene always yields the same admitted set.
     */
    public static <T> List<T> prioritize(List<T> admitted, Function<T, EntityCategory> category,
                                         ToDoubleFunction<T> distanceSq, Function<T, UUID> uuid, int cap) {
        if (cap <= 0 || admitted.isEmpty()) return List.of();
        List<T> sorted = new ArrayList<>(admitted);
        sorted.sort(Comparator.<T>comparingInt(t -> category.apply(t).ordinal())
                .thenComparingDouble(distanceSq)
                .thenComparing(uuid));
        return sorted.size() > cap ? List.copyOf(sorted.subList(0, cap)) : List.copyOf(sorted);
    }

    private TargetPolicy() {}
}
