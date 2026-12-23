package com.crims.effectiveinstruments.aura;

import com.crims.effectiveinstruments.performer.IAuraPerformer;
import com.crims.effectiveinstruments.performer.OwnerResolver;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.scores.Team;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * Reusable target resolution shared by the legacy effect path
 * ({@link AuraApplicator}) and the native spell hooks
 * ({@code compat/irons_spellbooks}). Gathers the {@link TargetPolicy.Facts} for a
 * candidate from the live world and applies {@link TargetPolicy}; the spell hooks
 * call {@link #select} again at every native pulse because ownership, teams and
 * targets change while a field is alive.
 *
 * <p>Server thread only.
 */
public final class AuraTargetResolver {

    /** An admitted candidate with the data its priority depends on. */
    public record Admitted(LivingEntity entity, EntityCategory category, double distanceSq) {}

    /** Decision for one candidate, independent of range and cap. */
    public static TargetPolicy.Decision decide(IAuraPerformer performer, LivingEntity candidate,
                                               TargetingProfile profile, Set<Identifier> extraPets) {
        LivingEntity source = performer.entity();
        boolean self = candidate == source;
        EntityCategory category = self ? EntityCategory.MUSICIAN
                : EntityCategory.classify(performer, candidate, extraPets);
        boolean offensive = profile.offensive();
        boolean candidateIsPlayer = candidate instanceof Player;

        Optional<UUID> candidateOwner = self || candidateIsPlayer ? Optional.empty() : OwnerResolver.ownerOf(candidate);
        boolean ownershipUnresolved = offensive && !self && !candidateIsPlayer
                && candidateOwner.isEmpty() && OwnerResolver.ownershipUnresolved(candidate);

        MinecraftServer server = source.level().getServer();
        boolean ownedByPlayer = candidateOwner.isPresent() && server != null
                && isPlayerUuid(server, candidateOwner.get());
        Optional<UUID> performerOwner = performer.ownerUuid();
        boolean performerPlayerSide = performer.isPlayer()
                || (performerOwner.isPresent() && server != null && isPlayerUuid(server, performerOwner.get()));
        boolean pvpAllowed = !(source.level() instanceof net.minecraft.server.level.ServerLevel sl) || sl.isPvpAllowed();

        TargetPolicy.Facts facts = new TargetPolicy.Facts(
                self,
                candidate.isAlive(),
                candidate.isSpectator(),
                candidate.level() == source.level(),
                category,
                candidateIsPlayer,
                ownedByPlayer,
                performerPlayerSide,
                pvpAllowed,
                offensive && !self && teamProtected(performer, candidate, server),
                ownershipUnresolved);
        TargetPolicy.Decision d = TargetPolicy.decide(facts, offensive, profile.allowedCategories());
        // 1.7.0: npcs.allowTargets = false makes adapter NPCs invisible to auras.
        if (d.admitted() && !self && !candidateIsPlayer
                && !com.crims.effectiveinstruments.performer.NpcPolicy.targetsAllowed()
                && com.crims.effectiveinstruments.performer.PerformerRegistry.isAdapterNpc(candidate)) {
            return new TargetPolicy.Decision(false, category, TargetPolicy.Exclusion.CATEGORY_DISABLED);
        }
        return d;
    }

    /**
     * Admitted targets inside a sphere, in priority order, capped.
     *
     * @param candidates       entities from the native (or EI) search volume
     * @param center           area center (cast location)
     * @param radius           effective radius in blocks
     * @param nativeConstraint native physical constraint applied after policy (line of
     *                         sight, relationship heuristics, ...), or {@code null}
     */
    public static List<Admitted> select(IAuraPerformer performer, Iterable<? extends Entity> candidates,
                                        Vec3 center, double radius, TargetingProfile profile,
                                        Set<Identifier> extraPets,
                                        @Nullable Predicate<LivingEntity> nativeConstraint) {
        int cap = profile.maxTargetsPerTick();
        if (cap <= 0) return List.of();
        double radiusSq = radius * radius;
        List<Admitted> admitted = new ArrayList<>();
        boolean sawSelf = false;
        for (Entity e : candidates) {
            if (!(e instanceof LivingEntity living)) continue;
            if (living == performer.entity()) sawSelf = true;
            consider(performer, living, center, radiusSq, profile, extraPets, nativeConstraint, admitted);
        }
        // The performer is excluded by most native "entities except source" searches;
        // positive auras always consider it.
        if (!sawSelf && !profile.offensive()) {
            consider(performer, performer.entity(), center, radiusSq, profile, extraPets, nativeConstraint, admitted);
        }
        return TargetPolicy.prioritize(admitted, Admitted::category, Admitted::distanceSq,
                a -> a.entity().getUUID(), cap);
    }

    /** Legacy entry point: performer-centered sphere search. */
    public static List<LivingEntity> gather(IAuraPerformer performer, int radius, TargetingProfile profile,
                                            Set<Identifier> extraPets) {
        LivingEntity source = performer.entity();
        if (!(source.level() instanceof ServerLevel level)) return List.of();
        AABB box = source.getBoundingBox().inflate(radius);
        // 1.7.0 (handoff §7): living-entity query — items, projectiles and other
        // non-living entities are never materialised for the policy pass.
        List<Admitted> picked = select(performer,
                level.getEntitiesOfClass(LivingEntity.class, box, e -> e != source && e.isAlive()),
                source.position(), radius, profile, extraPets, null);
        List<LivingEntity> out = new ArrayList<>(picked.size());
        for (Admitted a : picked) out.add(a.entity());
        return out;
    }

    private static void consider(IAuraPerformer performer, LivingEntity living, Vec3 center, double radiusSq,
                                 TargetingProfile profile, Set<Identifier> extraPets,
                                 @Nullable Predicate<LivingEntity> nativeConstraint, List<Admitted> out) {
        double d = living.position().distanceToSqr(center);
        if (d > radiusSq) return;
        TargetPolicy.Decision decision = decide(performer, living, profile, extraPets);
        if (!decision.admitted()) return;
        if (nativeConstraint != null && !nativeConstraint.test(living)) return;
        out.add(new Admitted(living, decision.category(), d));
    }

    /**
     * Scoreboard protection: the performer side (the player, or the NPC's owning
     * player when online, else the NPC itself) and the candidate are on allied teams
     * with friendly fire disabled.
     */
    private static boolean teamProtected(IAuraPerformer performer, LivingEntity candidate,
                                         @Nullable MinecraftServer server) {
        Team attackerTeam = performer.entity().getTeam();
        if (attackerTeam == null && !performer.isPlayer() && server != null) {
            Optional<ServerPlayer> owner = performer.ownerIfOnline(server);
            if (owner.isPresent()) attackerTeam = owner.get().getTeam();
        }
        if (attackerTeam == null) return false;
        Team targetTeam = candidate.getTeam();
        return targetTeam != null && attackerTeam.isAlliedTo(targetTeam) && !attackerTeam.isAllowFriendlyFire();
    }

    private static boolean isPlayerUuid(MinecraftServer server, UUID id) {
        if (server.getPlayerList().getPlayer(id) != null) return true;
        // Offline owners still count as players for PvP protection when the profile
        // cache knows them (a tamed pet's owner logged off is still a player's pet).
        return server.services().nameToIdCache() != null && server.services().nameToIdCache().get(id).isPresent();
    }

    private AuraTargetResolver() {}
}
