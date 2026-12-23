package com.crims.effectiveinstruments.compat.irons_spellbooks;

import com.crims.effectiveinstruments.aura.Polarity;
import com.crims.effectiveinstruments.aura.TargetingProfile;
import com.crims.effectiveinstruments.performer.PerformerTier;
import com.crims.effectiveinstruments.spell.FieldStats;
import com.crims.effectiveinstruments.spell.PerformanceCastContext;
import com.crims.effectiveinstruments.spell.StopReason;
import io.redspace.ironsspellbooks.entity.spells.AoeEntity;
import io.redspace.ironsspellbooks.entity.spells.target_area.TargetedAreaEntity;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

import javax.annotation.Nullable;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Provenance and lifecycle of the native entities EI casts create ("field
 * families"). A family is one committed cast of a persistent spell: its exact
 * entity UUIDs (the field, a required visual helper, a child such as Poison
 * Splash → Poison Cloud), owning cast token, performer, dimension, creation and
 * expiry, and catalog revision.
 *
 * <ul>
 *   <li>Entities are recorded through a <em>scoped</em> join hook: only the
 *       expected classes joining inside the committing cast (or a tagged parent's
 *       child-spawn scope) are tagged — never "whatever this musician owns", which
 *       would capture their ordinary spells.</li>
 *   <li>Restrictions apply before the first actionable tick: tagged on join, the
 *       field is grounded and shrunk to EI's radius immediately.</li>
 *   <li>Each tagged entity carries a persistent NBT marker. A tagged entity that
 *       re-joins from disk (chunk reload, restart) is discarded before its first
 *       effect tick — fail-closed, no chunk force-loading to find an owner.</li>
 *   <li>Families end on stop/break/death/logout/dimension change/removal/reload,
 *       on inactivity, on expiry, and before a replacement family is committed
 *       beyond the per-performer limit. Only that family's entities are removed;
 *       native status effects already applied expire naturally.</li>
 * </ul>
 */
final class IronsFieldRegistry {

    /** Persistent-data key of the provenance marker. */
    static final String TAG = "effectiveinstruments_spell_field";
    /** Session id: tagged entities from an earlier server session are always orphans. */
    static final UUID SESSION = UUID.randomUUID();
    /** Grace after native lifetime before a family is force-ended. */
    static final int EXPIRY_GRACE_TICKS = 40;

    /**
     * One field family.
     *
     * @param radius EI-restricted radius of the family's area (never larger than native)
     */
    record Family(UUID familyId, UUID castToken, UUID performerId, @Nullable UUID ownerId,
                  ResourceKey<Level> dimension, ResourceLocation spellId, NativeSpellAdapter adapter,
                  PerformerTier tier, Polarity polarity, TargetingProfile profile, float radius, Vec3 center,
                  long createdTick, long expiryTick, long revision, boolean allowTransformations,
                  Set<UUID> entities) {
        boolean support() {
            return polarity == Polarity.POSITIVE;
        }
    }

    private static final Map<UUID, Family> BY_ID = new HashMap<>();
    private static final Map<UUID, Family> BY_ENTITY = new HashMap<>();
    private static final Map<UUID, ArrayDeque<Family>> BY_PERFORMER = new HashMap<>();
    private static long lastTickCheck = Long.MIN_VALUE;

    // --- Families -------------------------------------------------------------

    /**
     * Open a family for a committing field cast. Ends the performer's oldest families
     * first so at most {@code maxFamilies} remain afterwards.
     */
    static Family begin(PerformanceCastContext ctx, NativeSpellAdapter adapter, int lifetimeTicks,
                        float radius, Vec3 center, long now) {
        ArrayDeque<Family> mine = BY_PERFORMER.computeIfAbsent(ctx.performer().entity().getUUID(), k -> new ArrayDeque<>());
        while (mine.size() >= Math.max(1, ctx.maxFieldFamilies())) {
            end(mine.peekFirst(), StopReason.REPLACED);
        }
        Family f = new Family(UUID.randomUUID(), ctx.castToken(), ctx.performer().entity().getUUID(), ctx.ownerUuid(),
                ctx.dimension(), adapter.spellId, adapter, ctx.tier(), ctx.polarity(), ctx.profile(), radius, center,
                now, now + Math.max(1, lifetimeTicks) + EXPIRY_GRACE_TICKS, ctx.catalogRevision(),
                ctx.allowMobTransformations(), new LinkedHashSet<>());
        BY_ID.put(f.familyId(), f);
        BY_PERFORMER.computeIfAbsent(f.performerId(), k -> new ArrayDeque<>()).addLast(f);
        return f;
    }

    @Nullable
    static Family familyOf(Entity entity) {
        return BY_ENTITY.get(entity.getUUID());
    }

    static boolean isOwned(Entity entity) {
        return BY_ENTITY.containsKey(entity.getUUID());
    }

    /** Remove the family's entities and forget it. */
    static void end(@Nullable Family f, StopReason reason) {
        if (f == null || BY_ID.remove(f.familyId()) == null) return;
        ArrayDeque<Family> mine = BY_PERFORMER.get(f.performerId());
        if (mine != null) {
            mine.remove(f);
            if (mine.isEmpty()) BY_PERFORMER.remove(f.performerId());
        }
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        ServerLevel level = server == null ? null : server.getLevel(f.dimension());
        for (UUID id : List.copyOf(f.entities())) {
            BY_ENTITY.remove(id);
            if (level == null) continue;
            Entity e = level.getEntity(id);
            if (e != null && !e.isRemoved()) e.discard();
        }
        f.entities().clear();
        IronsSpellProvider.debug("field family {} of {} ended: {}", f.spellId(), f.performerId(), reason);
    }

    static void stopPerformer(UUID performerId, StopReason reason) {
        ArrayDeque<Family> mine = BY_PERFORMER.get(performerId);
        if (mine == null) return;
        for (Family f : List.copyOf(mine)) end(f, reason);
    }

    static void stopAll(StopReason reason) {
        for (Family f : List.copyOf(BY_ID.values())) end(f, reason);
        BY_ENTITY.clear();
        BY_PERFORMER.clear();
    }

    static FieldStats stats(UUID performerId) {
        ArrayDeque<Family> mine = BY_PERFORMER.get(performerId);
        if (mine == null) return FieldStats.NONE;
        int entities = 0;
        for (Family f : mine) entities += f.entities().size();
        return new FieldStats(mine.size(), entities);
    }

    static int ownedEntityCount(UUID performerId) {
        return stats(performerId).entities();
    }

    static int familyCount() {
        return BY_ID.size();
    }

    // --- Join / leave hooks ---------------------------------------------------

    /**
     * Scoped capture + fail-closed disposal. Registered on the Forge bus by the
     * provider; runs for server-side joins only.
     */
    static void onEntityJoin(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide()) return;
        Entity entity = event.getEntity();
        IronsCastScope.Scope scope = IronsCastScope.currentSpawnScope();
        if (scope != null && scope.family() != null && expected(scope, entity)) {
            Family f = scope.family();
            int owned = ownedEntityCount(f.performerId());
            int cap = IronsSpellProvider.maxOwnedEntities();
            if (owned >= cap) {
                // Bounded child entities: an over-cap spawn of an EI cast never enters the world.
                event.setCanceled(true);
                IronsSpellProvider.debug("blocked {} spawn for {}: owned-entity cap {}", entity.getType(), f.performerId(), cap);
                return;
            }
            tag(entity, f);
            align(entity, f);
            return;
        }
        if (event.loadedFromDisk() && entity.getPersistentData().contains(TAG)) {
            // A dormant EI field from an unloaded chunk or an earlier session: never let
            // it resume as an unfiltered native entity.
            CompoundTag tag = entity.getPersistentData().getCompound(TAG);
            Family live = tag.hasUUID("family") ? BY_ID.get(tag.getUUID("family")) : null;
            if (live != null) {
                live.entities().remove(entity.getUUID());
                BY_ENTITY.remove(entity.getUUID());
            }
            event.setCanceled(true);
            IronsSpellProvider.debug("discarded orphaned EI spell entity {} at {}", entity.getType(), entity.blockPosition());
        }
    }

    static void onEntityLeave(EntityLeaveLevelEvent event) {
        if (event.getLevel().isClientSide()) return;
        Family f = BY_ENTITY.remove(event.getEntity().getUUID());
        if (f == null) return;
        f.entities().remove(event.getEntity().getUUID());
        // Native expiry, anti-magic / counterspell removal and chunk unload all land here.
        // A removed field is authoritative: the family ends and is not respawned until a
        // genuinely new cast clears its cooldown.
        if (f.entities().isEmpty()) end(f, StopReason.REMOVED);
    }

    /** Periodic validation: expiry, missing/dead/moved performers, stale revisions. */
    static void tick(MinecraftServer server, long now, long revision) {
        if (BY_ID.isEmpty()) return;
        if (lastTickCheck != Long.MIN_VALUE && now >= lastTickCheck && now - lastTickCheck < 10) return;
        lastTickCheck = now;
        for (Family f : List.copyOf(BY_ID.values())) {
            if (now > f.expiryTick() || now < f.createdTick()) {
                end(f, StopReason.SILENCE);
                continue;
            }
            if (f.revision() != revision) {
                end(f, StopReason.RELOAD);
                continue;
            }
            ServerLevel level = server.getLevel(f.dimension());
            Entity performer = level == null ? null : level.getEntity(f.performerId());
            if (performer == null) {
                performer = server.getPlayerList().getPlayer(f.performerId());
                if (performer != null && performer.level() != level) {
                    end(f, StopReason.DIMENSION_CHANGE);
                    continue;
                }
            }
            if (performer == null || !performer.isAlive()) {
                end(f, performer == null ? StopReason.REMOVED : StopReason.DEATH);
            }
        }
    }

    // --- Helpers --------------------------------------------------------------

    private static boolean expected(IronsCastScope.Scope scope, Entity entity) {
        NativeSpellAdapter adapter = scope.adapter();
        List<Class<? extends Entity>> classes = scope.kind() == IronsCastScope.Kind.CHILD_SPAWN
                ? adapter.childClasses() : adapter.spawnedClasses();
        for (Class<? extends Entity> c : classes) {
            if (c.isInstance(entity)) return true;
        }
        return false;
    }

    private static void tag(Entity entity, Family f) {
        CompoundTag tag = new CompoundTag();
        tag.putUUID("family", f.familyId());
        tag.putUUID("performer", f.performerId());
        tag.putUUID("session", SESSION);
        tag.putString("spell", f.spellId().toString());
        tag.putLong("created", f.createdTick());
        entity.getPersistentData().put(TAG, tag);
        f.entities().add(entity.getUUID());
        BY_ENTITY.put(entity.getUUID(), f);
    }

    /**
     * Restrictions before the first actionable tick: keep the field at the
     * grounded cast location and align its native radius with EI's (smaller) one.
     */
    private static void align(Entity entity, Family f) {
        if (f.adapter().catalog.groundPlaced()) {
            Vec3 c = f.center();
            entity.setPos(c.x, c.y, c.z);
        }
        if (entity instanceof AoeEntity aoe && aoe.getRadius() > f.radius()) {
            aoe.setRadius(f.radius());
        } else if (entity instanceof TargetedAreaEntity visual && visual.getRadius() > f.radius()) {
            visual.setRadius(f.radius());
        }
    }

    /** Families of a performer, oldest first (diagnostics). */
    static List<Family> familiesOf(UUID performerId) {
        ArrayDeque<Family> mine = BY_PERFORMER.get(performerId);
        return mine == null ? List.of() : new ArrayList<>(mine);
    }

    /** Test/diagnostic: drop bookkeeping without touching the world. */
    static void forgetAll() {
        BY_ID.clear();
        BY_ENTITY.clear();
        BY_PERFORMER.clear();
    }

    /** Iterate families (diagnostics). */
    static Iterator<Family> iterator() {
        return List.copyOf(BY_ID.values()).iterator();
    }

    private IronsFieldRegistry() {}
}
