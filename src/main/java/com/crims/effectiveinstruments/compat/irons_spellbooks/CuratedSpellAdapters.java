package com.crims.effectiveinstruments.compat.irons_spellbooks;

import com.crims.effectiveinstruments.aura.AuraTargetResolver;
import com.crims.effectiveinstruments.spell.DefaultSpellCatalog.CatalogSpell;
import io.redspace.ironsspellbooks.api.spells.AbstractSpell;
import io.redspace.ironsspellbooks.api.util.Utils;
import io.redspace.ironsspellbooks.entity.spells.EarthquakeAoe;
import io.redspace.ironsspellbooks.entity.spells.HealingAoe;
import io.redspace.ironsspellbooks.entity.spells.poison_cloud.PoisonCloud;
import io.redspace.ironsspellbooks.entity.spells.poison_cloud.PoisonSplash;
import io.redspace.ironsspellbooks.entity.spells.target_area.TargetedAreaEntity;
import io.redspace.ironsspellbooks.spells.holy.FortifySpell;
import io.redspace.ironsspellbooks.util.ModTags;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/**
 * The eight reviewed first-release adapters (Iron's {@value NativeSpellAdapter#API_FAMILY}).
 * Geometry mirrors the native spell classes; EI may only restrict it. Line-of-sight
 * spells re-use the native {@code Utils.hasLineOfSight} so the admitted set matches
 * what the native loop could reach. No other spell id is ever auto-cast.
 */
final class CuratedSpellAdapters {

    /** All reviewed adapters by spell id. */
    static Map<ResourceLocation, NativeSpellAdapter> all() {
        Map<ResourceLocation, NativeSpellAdapter> map = new LinkedHashMap<>();
        for (NativeSpellAdapter a : List.of(new HealingCircle(), new Fortify(), new Cleanse(), new Frostwave(),
                new HeatSurge(), new Shockwave(), new Earthquake(), new PoisonSplashAdapter())) {
            map.put(a.spellId, a);
        }
        return map;
    }

    /** HC — {@code irons_spellbooks:healing_circle}. */
    static final class HealingCircle extends NativeSpellAdapter {
        HealingCircle() { super(CatalogSpell.HEALING_CIRCLE); }

        @Override float nativeRadius(AbstractSpell spell, int level, LivingEntity caster) { return 5f; }

        @Override int fieldLifetimeTicks(AbstractSpell spell, int level, LivingEntity caster) { return 200; }

        @Override List<Class<? extends Entity>> spawnedClasses() {
            return List.of(HealingAoe.class, TargetedAreaEntity.class);
        }

        @Override String interception() {
            return "TargetEntityCastData(performer) replaces the 32-block raycast; HealingAoe + its "
                    + "TargetedAreaEntity visual are tagged into the cast's family on join, moved to the ground "
                    + "under the performer and shrunk to EI's radius; every AoeEntity.checkHits pulse recomputes "
                    + "the admitted set; HealingAoe.applyEffect HEAD vetoes non-admitted targets and its "
                    + "Utils.shouldHealEntity call is redirected to the admitted set (native relationship or a "
                    + "verified EI ally)";
        }

        @Override String safeguards() {
            return "heal amount, SpellHealEvent and holy spell power stay native; the field stays where it was "
                    + "cast; one family per performer; removed on stop/break/death/dimension change/reload";
        }
    }

    /** FT — {@code irons_spellbooks:fortify}. */
    static final class Fortify extends NativeSpellAdapter {
        Fortify() { super(CatalogSpell.FORTIFY); }

        @Override float nativeRadius(AbstractSpell spell, int level, LivingEntity caster) { return FortifySpell.radius; }

        @Override boolean inArea(Vec3 center, LivingEntity target, double radius) {
            // Native: AABB ±radius around the caster and distanceTo <= radius.
            return target.position().distanceToSqr(center) <= radius * radius;
        }

        @Override String interception() {
            return "the Utils.shouldHealEntity call inside FortifySpell's per-target lambda is redirected to the "
                    + "admitted set, so the Fortify effect and its absorption particles reach only admitted allies";
        }

        @Override String safeguards() {
            return "applied once per committed cast; native 2-minute Fortify effect, spell-power amplifier and "
                    + "the native (long) cooldown are kept — repeated notes cannot replenish absorption; "
                    + "onServerPreCast is not called (it only spawns a targeting visual and a loop sound)";
        }
    }

    /** CL — {@code irons_spellbooks:cleanse}. */
    static final class Cleanse extends NativeSpellAdapter {
        Cleanse() { super(CatalogSpell.CLEANSE); }

        @Override float nativeRadius(AbstractSpell spell, int level, LivingEntity caster) { return 3f; }

        @Override Vec3 searchCenter(LivingEntity caster, Vec3 castCenter) {
            return caster.getBoundingBox().getCenter();
        }

        @Override boolean inArea(Vec3 center, LivingEntity target, double radius) {
            // Native: AABB.ofSize(caster bounding-box center, 6, 6, 6) — an axis-aligned box.
            Vec3 p = target.getBoundingBox().getCenter();
            double half = radius + target.getBbWidth() * 0.5;
            return Math.abs(p.x - center.x) <= half && Math.abs(p.z - center.z) <= half
                    && Math.abs(p.y - center.y) <= radius + target.getBbHeight() * 0.5;
        }

        @Override boolean useful(List<AuraTargetResolver.Admitted> admitted) {
            // Only commit (and spend the native cooldown) when an admitted ally carries a
            // harmful effect Cleanse may remove — cleanse-immune effects never count.
            for (AuraTargetResolver.Admitted a : admitted) {
                for (MobEffectInstance inst : a.entity().getActiveEffects()) {
                    if (inst.getEffect().getCategory() == MobEffectCategory.HARMFUL
                            && !BuiltInRegistries.MOB_EFFECT.wrapAsHolder(inst.getEffect()).is(ModTags.CLEANSE_IMMUNE)) {
                        return true;
                    }
                }
            }
            return false;
        }

        @Override String interception() {
            return "the Utils.shouldHealEntity call inside CleanseSpell's per-target lambda is redirected to the "
                    + "admitted set; native removal (harmful only, cleanse_immune tag respected) is unchanged";
        }

        @Override String safeguards() {
            return "not committed when no admitted ally has a removable harmful effect (No valid targets); "
                    + "checkPreCastConditions is not called (it only spawns a targeting visual)";
        }
    }

    /** Shared radial-wave geometry: native sphere around the caster with line of sight. */
    abstract static class Wave extends NativeSpellAdapter {
        Wave(CatalogSpell s) { super(s); }

        @Override Predicate<LivingEntity> nativeConstraint(LivingEntity caster, ServerLevel level) {
            return t -> Utils.hasLineOfSight(level, caster, t, true);
        }
    }

    /** FW — {@code irons_spellbooks:frostwave}. */
    static final class Frostwave extends Wave {
        Frostwave() { super(CatalogSpell.FROSTWAVE); }

        @Override float nativeRadius(AbstractSpell spell, int level, LivingEntity caster) { return 6 + level * .75f; }

        @Override String interception() {
            return "FrostwaveSpell.onCast's Level.getEntities result is filtered to the admitted set before the "
                    + "native loop, so Chilled, snowflake particles and every secondary effect reach admitted "
                    + "targets only; native friendly-fire and line-of-sight predicates still apply";
        }

        @Override String safeguards() {
            return "Chilled duration and spell power stay native; centered on the performer at completion";
        }
    }

    /** HS — {@code irons_spellbooks:heat_surge}. */
    static final class HeatSurge extends Wave {
        HeatSurge() { super(CatalogSpell.HEAT_SURGE); }

        @Override float nativeRadius(AbstractSpell spell, int level, LivingEntity caster) { return 6 + level * .5f; }

        @Override String interception() {
            return "HeatSurgeSpell.onCast's Level.getEntities result is filtered to the admitted set before Rend "
                    + "and ignition are applied";
        }

        @Override String safeguards() {
            return "Rend amplifier and target ignition stay native (ignition of an admitted living target is part "
                    + "of the spell); no block is ever set alight";
        }
    }

    /** SW — {@code irons_spellbooks:shockwave}. */
    static final class Shockwave extends Wave {
        Shockwave() { super(CatalogSpell.SHOCKWAVE); }

        @Override float nativeRadius(AbstractSpell spell, int level, LivingEntity caster) { return 8 + level; }

        @Override Predicate<LivingEntity> nativeConstraint(LivingEntity caster, ServerLevel level) {
            // Native canHit: alive, pickable, not a spectator (alive/spectator are EI policy too).
            return t -> t.isPickable() && Utils.hasLineOfSight(level, caster, t, true);
        }

        @Override String interception() {
            return "ShockwaveSpell.onCast's Level.getEntities result is filtered to the admitted set; the "
                    + "Creeper.thunderHit call in its per-target lambda is skipped for EI casts unless "
                    + "allowMobTransformations=true";
        }

        @Override String safeguards() {
            return "lightning damage via native DamageSources.applyDamage (SpellDamageEvent, resistances, "
                    + "friendly fire); creepers are damaged but never charged by EI casts by default";
        }
    }

    /** EQ — {@code irons_spellbooks:earthquake}. */
    static final class Earthquake extends NativeSpellAdapter {
        Earthquake() { super(CatalogSpell.EARTHQUAKE); }

        @Override float nativeRadius(AbstractSpell spell, int level, LivingEntity caster) {
            return 4 + 4 * spell.getEntityPowerMultiplier(caster);
        }

        @Override int fieldLifetimeTicks(AbstractSpell spell, int level, LivingEntity caster) { return 20 * 12; }

        @Override List<Class<? extends Entity>> spawnedClasses() { return List.of(EarthquakeAoe.class); }

        @Override String interception() {
            return "TargetEntityCastData(performer) replaces the raycast; the EarthquakeAoe is tagged on join, "
                    + "grounded and shrunk to EI's radius; each checkHits pulse recomputes the admitted set and "
                    + "EarthquakeAoe.applyEffect HEAD vetoes everything else before hurt, slowness and knock-up";
        }

        @Override String safeguards() {
            return "tremor visuals are particles only (createTremorBlock never edits terrain); camera shake "
                    + "honors each player's reducedMotion; the quake stays where it was cast";
        }
    }

    /** PS — {@code irons_spellbooks:poison_splash}. */
    static final class PoisonSplashAdapter extends NativeSpellAdapter {
        PoisonSplashAdapter() { super(CatalogSpell.POISON_SPLASH); }

        @Override float nativeRadius(AbstractSpell spell, int level, LivingEntity caster) {
            // Splash footprint is the entity box (3.5 wide); the child cloud is radius 2.
            return 2f;
        }

        @Override int fieldLifetimeTicks(AbstractSpell spell, int level, LivingEntity caster) {
            return 6 + 100 + level * 40;
        }

        @Override List<Class<? extends Entity>> spawnedClasses() { return List.of(PoisonSplash.class); }

        @Override List<Class<? extends Entity>> childClasses() { return List.of(PoisonCloud.class); }

        @Override String interception() {
            return "TargetEntityCastData(performer) replaces the raycast; the PoisonSplash is tagged on join and "
                    + "grounded; its tick-4 checkHits and PoisonSplash.applyEffect are restricted to the admitted "
                    + "set; createPoisonCloud runs in a child-spawn scope so the PoisonCloud joins the same family, "
                    + "and every PoisonCloud pulse re-evaluates targets (entrants are filtered on later ticks)";
        }

        @Override String safeguards() {
            return "splash damage via native DamageSources.applyDamage; cloud poison/damage only on admitted "
                    + "targets; both stages removed with the family";
        }
    }

    private CuratedSpellAdapters() {}
}
