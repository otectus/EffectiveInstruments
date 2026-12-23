package com.crims.effectiveinstruments.compat.irons_spellbooks;

import com.crims.effectiveinstruments.aura.AuraAction;
import com.crims.effectiveinstruments.aura.AuraApplicator;
import com.crims.effectiveinstruments.aura.AuraTargetResolver;
import com.crims.effectiveinstruments.aura.EntityCategory;
import com.crims.effectiveinstruments.aura.TargetPolicy;
import com.crims.effectiveinstruments.aura.TargetingProfile;
import com.crims.effectiveinstruments.performer.IAuraPerformer;
import com.crims.effectiveinstruments.spell.DefaultSpellCatalog;
import io.redspace.ironsspellbooks.api.magic.MagicData;
import io.redspace.ironsspellbooks.api.spells.AbstractSpell;
import io.redspace.ironsspellbooks.api.spells.CastType;
import io.redspace.ironsspellbooks.api.util.Utils;
import io.redspace.ironsspellbooks.capabilities.magic.TargetEntityCastData;
import io.redspace.ironsspellbooks.entity.spells.AoeEntity;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.NeutralMob;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Audited bridge between EI's musical cast lifecycle and one registered native
 * Iron's spell. Each subclass ({@link CuratedSpellAdapters}) declares, for the
 * pinned API family:
 * <ul>
 *   <li>the spell id and permitted native cast types;</li>
 *   <li>placement and target-data requirements (no cursor raycast ever decides
 *       placement — {@link #prepareScratch} seeds performer target data);</li>
 *   <li>the native target-selection and delayed-effect interception points;</li>
 *   <li>expected spawned entity classes and child relationships;</li>
 *   <li>native radius/geometry ({@link #nativeRadius}, {@link #inArea}) — EI may only
 *       restrict it;</li>
 *   <li>cooldown/mana behavior and preconditions;</li>
 *   <li>which native pre-cast / completion hooks are used (none: see
 *       {@link #preCastHooks}) and how temporary data is cleaned;</li>
 *   <li>spell-specific secondary effects and safeguards.</li>
 * </ul>
 */
abstract class NativeSpellAdapter {

    /** API family every adapter was audited against. */
    static final String API_FAMILY = "1.20.1-3.16";

    final DefaultSpellCatalog.CatalogSpell catalog;
    final ResourceLocation spellId;

    NativeSpellAdapter(DefaultSpellCatalog.CatalogSpell catalog) {
        this.catalog = catalog;
        this.spellId = ResourceLocation.parse(catalog.spellId());
    }

    // --- Declarations ---------------------------------------------------------

    boolean support() {
        return catalog.support();
    }

    /** Native cast types this adapter accepts (all eight curated spells are LONG casts). */
    Set<CastType> permittedCastTypes() {
        return Set.of(CastType.LONG);
    }

    AuraAction.Placement placement() {
        return catalog.groundPlaced() ? AuraAction.Placement.PERFORMER_GROUND : AuraAction.Placement.PERFORMER;
    }

    boolean persistentField() {
        return catalog.kind() == DefaultSpellCatalog.FieldKind.PERSISTENT_FIELD;
    }

    /** Native entity classes the committed cast spawns (tagged into the cast's family). */
    List<Class<? extends Entity>> spawnedClasses() {
        return List.of();
    }

    /** Classes an owned entity spawns later (tagged into the parent's family). */
    List<Class<? extends Entity>> childClasses() {
        return List.of();
    }

    /** Native area radius in blocks for this caster and level. */
    abstract float nativeRadius(AbstractSpell spell, int level, LivingEntity caster);

    /** Native field lifetime in ticks, 0 for instant spells. */
    int fieldLifetimeTicks(AbstractSpell spell, int level, LivingEntity caster) {
        return 0;
    }

    /** Native pre-cast / completion hooks invoked (documentation + diagnostics). */
    String preCastHooks() {
        return "none — onServerPreCast/checkPreCastConditions only create targeting visuals or loop sounds "
                + "for a LONG cast; EI shows its own warmup and never calls onServerCastComplete "
                + "(it resets the live casting state)";
    }

    /** Native interception points (documentation + diagnostics). */
    abstract String interception();

    /** Secondary effects and safeguards (documentation + diagnostics). */
    abstract String safeguards();

    // --- Behaviour ------------------------------------------------------------

    /** Seed scratch cast data. Placed fields get the performer as target: no raycast decides placement. */
    void prepareScratch(MagicData scratch, LivingEntity caster) {
        if (catalog.groundPlaced()) scratch.setAdditionalCastData(new TargetEntityCastData(caster));
    }

    /**
     * Cast center at completion: the performer, or valid ground under it for placed
     * fields. {@code null} = no valid placement (no ground within reach).
     */
    @Nullable
    Vec3 castCenter(ServerLevel level, LivingEntity caster) {
        if (!catalog.groundPlaced()) return caster.position();
        Vec3 start = caster.position().add(0, 0.5, 0);
        BlockHitResult hit = level.clip(new ClipContext(start, start.add(0, -6.5, 0),
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, CollisionContext.empty()));
        if (hit.getType() == HitResult.Type.MISS) return null;
        return hit.getLocation();
    }

    /** Center of the native search volume (Cleanse uses the caster's bounding-box center). */
    Vec3 searchCenter(LivingEntity caster, Vec3 castCenter) {
        return castCenter;
    }

    /** Native area test for one target around {@code center}, restricted to {@code radius}. */
    boolean inArea(Vec3 center, LivingEntity target, double radius) {
        return target.position().distanceToSqr(center) <= radius * radius;
    }

    /** Native physical constraint (line of sight, pickability, ...), or null. */
    @Nullable
    Predicate<LivingEntity> nativeConstraint(LivingEntity caster, ServerLevel level) {
        return null;
    }

    /** True when the admitted set makes the cast worth spending a cooldown on. */
    boolean useful(List<AuraTargetResolver.Admitted> admitted) {
        return !admitted.isEmpty();
    }

    /**
     * Admitted targets for an instant cast or the pre-commit check of a field:
     * EI policy, then native geometry/physics, then (support) the native or verified
     * EI ally relation — prioritized and capped.
     */
    List<AuraTargetResolver.Admitted> selectTargets(IAuraPerformer perf, ServerLevel level, Vec3 center,
                                                    float radius, TargetingProfile profile) {
        LivingEntity caster = perf.entity();
        Vec3 search = searchCenter(caster, center);
        double reach = radius + 2.0;
        AABB box = new AABB(search, search).inflate(reach, reach, reach);
        List<LivingEntity> candidates = level.getEntitiesOfClass(LivingEntity.class, box);
        if (!candidates.contains(caster)) candidates = withCaster(candidates, caster);
        return admit(perf, level, candidates, search, radius, profile, caster);
    }

    /** Admitted targets for one pulse of an owned field entity. */
    List<AuraTargetResolver.Admitted> selectPulseTargets(IAuraPerformer perf, ServerLevel level, AoeEntity field,
                                                         IronsFieldRegistry.Family family) {
        Vec3 center = field.position();
        double r = Math.min(field.getRadius(), family.radius());
        double reach = r + 6.0;
        AABB box = new AABB(center, center).inflate(reach, reach, reach);
        List<LivingEntity> candidates = level.getEntitiesOfClass(LivingEntity.class, box);
        LivingEntity owner = perf.entity();
        if (!candidates.contains(owner)) candidates = withCaster(candidates, owner);
        return admitField(perf, level, field, candidates, r, family.profile(), owner);
    }

    // --- Helpers --------------------------------------------------------------

    final List<AuraTargetResolver.Admitted> admit(IAuraPerformer perf, ServerLevel level, List<LivingEntity> candidates,
                                                  Vec3 center, double radius, TargetingProfile profile,
                                                  LivingEntity caster) {
        Predicate<LivingEntity> physics = nativeConstraint(caster, level);
        Predicate<LivingEntity> area = t -> inArea(center, t, radius);
        Predicate<LivingEntity> constraint = physics == null ? area : area.and(physics);
        return finish(perf, candidates, center, profile, caster, constraint);
    }

    final List<AuraTargetResolver.Admitted> admitField(IAuraPerformer perf, ServerLevel level, AoeEntity field,
                                                       List<LivingEntity> candidates, double radius,
                                                       TargetingProfile profile, LivingEntity owner) {
        Vec3 center = field.position();
        Predicate<LivingEntity> area = t -> withinField(field, t, radius);
        return finish(perf, candidates, center, profile, owner, area);
    }

    private List<AuraTargetResolver.Admitted> finish(IAuraPerformer perf, List<LivingEntity> candidates, Vec3 center,
                                                     TargetingProfile profile, LivingEntity caster,
                                                     Predicate<LivingEntity> constraint) {
        if (!support()) {
            return AuraTargetResolver.select(perf, candidates, center, Double.MAX_VALUE, profile,
                    AuraApplicator.petAllowlist(), constraint);
        }
        // Support: EI policy + area uncapped first, then the relationship rule, then the cap —
        // so a relationship rejection never leaves an eligible ally outside the cap.
        TargetingProfile uncapped = new TargetingProfile(profile.allowedCategories(), Integer.MAX_VALUE, false);
        List<AuraTargetResolver.Admitted> considered = AuraTargetResolver.select(perf, candidates, center,
                Double.MAX_VALUE, uncapped, AuraApplicator.petAllowlist(), constraint);
        List<AuraTargetResolver.Admitted> allies = new ArrayList<>(considered.size());
        for (AuraTargetResolver.Admitted a : considered) {
            if (supportRelationship(caster, a)) allies.add(a);
        }
        return TargetPolicy.prioritize(allies, AuraTargetResolver.Admitted::category,
                AuraTargetResolver.Admitted::distanceSq, a -> a.entity().getUUID(), profile.maxTargetsPerTick());
    }

    /**
     * Support relationship: never heal an entity the caster is explicitly hostile to;
     * otherwise native {@code Utils.shouldHealEntity} or a verified EI ally relation
     * (self, owner, own pet / summon / allied NPC). Category inclusion alone is
     * permission to consider a target, not proof that an enemy is a friend.
     */
    static boolean supportRelationship(LivingEntity caster, AuraTargetResolver.Admitted a) {
        LivingEntity target = a.entity();
        if (caster instanceof NeutralMob nm && nm.isAngryAt(target)) return false;
        if (a.category() == EntityCategory.MUSICIAN || a.category() == EntityCategory.OWN_PET) return true;
        return Utils.shouldHealEntity(caster, target);
    }

    /** Native AoE footprint (circular or box), restricted to {@code radius}. */
    static boolean withinField(AoeEntity field, LivingEntity target, double radius) {
        if (field.isCircular()) {
            return target.distanceToSqr(field) <= radius * radius;
        }
        AABB box = field.getBoundingBox();
        double half = Math.min(box.getXsize() * 0.5, radius);
        Vec3 c = field.position();
        Vec3 p = target.position();
        return Math.abs(p.x - c.x) <= half + target.getBbWidth() * 0.5
                && Math.abs(p.z - c.z) <= half + target.getBbWidth() * 0.5
                && p.y + target.getBbHeight() >= box.minY - 0.5 && p.y <= box.maxY + 0.5;
    }

    private static List<LivingEntity> withCaster(List<LivingEntity> candidates, LivingEntity caster) {
        List<LivingEntity> out = new ArrayList<>(candidates.size() + 1);
        out.addAll(candidates);
        out.add(caster);
        return out;
    }
}
