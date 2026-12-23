package com.crims.effectiveinstruments.compat.irons_spellbooks;

import com.crims.effectiveinstruments.aura.AuraTargetResolver;
import com.crims.effectiveinstruments.config.EIClientConfig;
import com.crims.effectiveinstruments.performer.IAuraPerformer;
import com.crims.effectiveinstruments.performer.PerformerRegistry;
import com.crims.effectiveinstruments.spell.PresentationPrefs;
import com.crims.effectiveinstruments.spell.StopReason;
import io.redspace.ironsspellbooks.api.util.CameraShakeData;
import io.redspace.ironsspellbooks.api.util.CameraShakeManager;
import io.redspace.ironsspellbooks.api.util.Utils;
import io.redspace.ironsspellbooks.entity.spells.AoeEntity;
import io.redspace.ironsspellbooks.network.SyncCameraShakePacket;
import net.neoforged.neoforge.network.PacketDistributor;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Entry points for the EI-scoped Iron's hooks in {@code mixin/}. Every method is a
 * no-op pass-through unless the call happens inside an EI scope
 * ({@link IronsCastScope}) or concerns an EI-tagged entity
 * ({@link IronsFieldRegistry}) — ordinary Iron's casting is never altered.
 *
 * <p>Public only because mixin classes live in a sub-package. Not an API.
 */
public final class IronsHookBridge {

    // --- Instant offensive waves (Frostwave, Heat Surge, Shockwave) ------------

    /**
     * Filter the native {@code Level.getEntities} result of a radial wave to EI's
     * admitted set — before any effect, ignition, damage, motion or transformation.
     * Native friendly-fire / line-of-sight predicates have already run.
     */
    public static List<Entity> filterWaveTargets(List<Entity> nativeTargets, Entity source) {
        IronsCastScope.Scope scope = IronsCastScope.currentCast();
        if (scope == null || scope.caster() != source || scope.support()) return nativeTargets;
        List<Entity> out = new ArrayList<>(Math.min(nativeTargets.size(), scope.admitted().size()));
        for (Entity e : nativeTargets) {
            if (e instanceof LivingEntity && scope.admits(e)) out.add(e);
        }
        return out;
    }

    /** Shockwave's creeper branch: skip {@code thunderHit} for EI casts unless transformations are allowed. */
    public static boolean suppressThunderHit() {
        IronsCastScope.Scope scope = IronsCastScope.currentCast();
        return scope != null && scope.suppressTransformations();
    }

    // --- Support (Fortify, Cleanse, Healing Circle) ----------------------------

    /**
     * Replacement for {@code Utils.shouldHealEntity} at the redirected native call
     * sites. Inside an EI cast or pulse of the same healer the admitted set decides
     * (EI inclusion, hard exclusions, cap, range and the native-or-verified-ally
     * relation were applied when it was built); anywhere else the native method runs.
     */
    public static boolean shouldHeal(Entity healer, Entity target) {
        IronsCastScope.Scope scope = IronsCastScope.current();
        if (scope != null && scope.support() && scope.caster() == healer
                && (scope.kind() == IronsCastScope.Kind.CAST || scope.kind() == IronsCastScope.Kind.PULSE)) {
            return scope.admits(target);
        }
        return Utils.shouldHealEntity(healer, target);
    }

    public static boolean shouldHeal(LivingEntity healer, LivingEntity target) {
        IronsCastScope.Scope scope = IronsCastScope.current();
        if (scope != null && scope.support() && scope.caster() == healer
                && (scope.kind() == IronsCastScope.Kind.CAST || scope.kind() == IronsCastScope.Kind.PULSE)) {
            return scope.admits(target);
        }
        return Utils.shouldHealEntity(healer, target);
    }

    // --- Persistent fields -----------------------------------------------------

    /**
     * {@code AoeEntity.checkHits} HEAD. For an EI-owned field: validate the family
     * (fail closed — discard and cancel when invalid), recompute the admitted set for
     * this pulse and open a PULSE scope. Returns true to cancel the native pulse.
     */
    public static boolean onCheckHitsHead(AoeEntity field) {
        IronsFieldRegistry.Family family = IronsFieldRegistry.familyOf(field);
        if (family == null) return false;
        if (!(field.level() instanceof ServerLevel level)) return false;
        LivingEntity performer = resolvePerformer(level, family);
        if (performer == null || !performer.isAlive()) {
            IronsFieldRegistry.end(family, performer == null ? StopReason.REMOVED : StopReason.DEATH);
            return true;
        }
        Optional<IAuraPerformer> perf = PerformerRegistry.wrap(performer, family.tier());
        if (perf.isEmpty()) {
            IronsFieldRegistry.end(family, StopReason.REMOVED);
            return true;
        }
        List<AuraTargetResolver.Admitted> admitted =
                family.adapter().selectPulseTargets(perf.get(), level, field, family);
        Set<UUID> ids = new HashSet<>();
        for (AuraTargetResolver.Admitted a : admitted) ids.add(a.entity().getUUID());
        IronsCastScope.push(new IronsCastScope.Scope(IronsCastScope.Kind.PULSE, family, performer,
                family.support(), ids, field, family.adapter(), !family.allowTransformations()));
        return false;
    }

    /** {@code AoeEntity.checkHits} RETURN: close this field's PULSE scope. */
    public static void onCheckHitsReturn(AoeEntity field) {
        IronsCastScope.Scope scope = IronsCastScope.forSubject(IronsCastScope.Kind.PULSE, field);
        if (scope != null) IronsCastScope.pop(scope);
    }

    /**
     * {@code applyEffect} HEAD of the owned field classes. Inside this field's pulse
     * the admitted set decides; called outside a pulse, a single-target policy
     * decision is made against the live performer (fail closed). Returns true to
     * cancel — no damage, healing, status effect or motion for that target.
     */
    public static boolean onApplyEffectHead(AoeEntity field, LivingEntity target) {
        IronsFieldRegistry.Family family = IronsFieldRegistry.familyOf(field);
        if (family == null) return false;
        IronsCastScope.Scope pulse = IronsCastScope.forSubject(IronsCastScope.Kind.PULSE, field);
        if (pulse != null) return !pulse.admits(target);
        if (!(field.level() instanceof ServerLevel level)) return true;
        LivingEntity performer = resolvePerformer(level, family);
        if (performer == null) return true;
        Optional<IAuraPerformer> perf = PerformerRegistry.wrap(performer, family.tier());
        if (perf.isEmpty()) return true;
        boolean ok = !family.adapter().admitField(perf.get(), level, field, List.of(target),
                Math.min(field.getRadius(), family.radius()), family.profile(), performer).isEmpty();
        return !ok;
    }

    /** {@code PoisonSplash.createPoisonCloud} HEAD: the child joins the parent's family. */
    public static void onCreateChildHead(AoeEntity parent) {
        IronsFieldRegistry.Family family = IronsFieldRegistry.familyOf(parent);
        if (family == null) return;
        IronsCastScope.push(new IronsCastScope.Scope(IronsCastScope.Kind.CHILD_SPAWN, family,
                parentOwner(parent), family.support(), Set.of(), parent, family.adapter(),
                !family.allowTransformations()));
    }

    public static void onCreateChildReturn(AoeEntity parent) {
        IronsCastScope.Scope scope = IronsCastScope.forSubject(IronsCastScope.Kind.CHILD_SPAWN, parent);
        if (scope != null) IronsCastScope.pop(scope);
    }

    /** Owned field's own tick: a PRESENTATION scope for native particles / camera shake. */
    public static void onFieldTickHead(Entity field) {
        IronsFieldRegistry.Family family = IronsFieldRegistry.familyOf(field);
        if (family == null || field.level().isClientSide()) return;
        IronsCastScope.push(new IronsCastScope.Scope(IronsCastScope.Kind.PRESENTATION, family,
                parentOwner(field), family.support(), Set.of(), field, family.adapter(),
                !family.allowTransformations()));
    }

    public static void onFieldTickReturn(Entity field) {
        IronsCastScope.Scope scope = IronsCastScope.forSubject(IronsCastScope.Kind.PRESENTATION, field);
        if (scope != null) IronsCastScope.pop(scope);
    }

    // --- Presentation limits (EI scopes only) ----------------------------------

    /**
     * {@code MagicManager.spawnParticles} HEAD. Inside an EI scope, send the native
     * particles per player honoring that player's EI {@code particlesMode}
     * (NONE skips, MINIMAL sends a quarter). Returns true when handled (cancel native).
     */
    public static boolean onSpawnParticles(Level level, ParticleOptions particle, double x, double y, double z,
                                           int count, double dx, double dy, double dz, double speed, boolean force) {
        if (!IronsCastScope.active() || !(level instanceof ServerLevel sl)) return false;
        MinecraftServer server = sl.getServer();
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            EIClientConfig.ParticlesMode mode = PresentationPrefs.of(p.getUUID()).particles();
            if (mode == EIClientConfig.ParticlesMode.NONE) continue;
            int n = count;
            if (mode == EIClientConfig.ParticlesMode.MINIMAL && count > 1) n = Math.max(1, count / 4);
            sl.sendParticles(p, particle, force, x, y, z, n, dx, dy, dz, speed);
        }
        return true;
    }

    /**
     * {@code CameraShakeManager.addCameraShake} HEAD. Inside an EI scope, register the
     * shake natively but sync it only to players without EI {@code reducedMotion}.
     * Returns true when handled (cancel native broadcast).
     */
    public static boolean onAddCameraShake(CameraShakeData data) {
        if (!IronsCastScope.active()) return false;
        MinecraftServer server = net.neoforged.neoforge.server.ServerLifecycleHooks.getCurrentServer();
        if (server == null) return false;
        CameraShakeManager.cameraShakeData.add(data);
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (PresentationPrefs.of(p.getUUID()).reducedMotion()) continue;
            PacketDistributor.sendToPlayer(p, new SyncCameraShakePacket(data, false));
        }
        return true;
    }

    // --- Helpers ---------------------------------------------------------------

    private static LivingEntity resolvePerformer(ServerLevel level, IronsFieldRegistry.Family family) {
        Entity e = level.getEntity(family.performerId());
        if (e == null) e = level.getServer().getPlayerList().getPlayer(family.performerId());
        if (e != null && e.level() != level) return null;
        return e instanceof LivingEntity le ? le : null;
    }

    private static LivingEntity parentOwner(Entity field) {
        if (field instanceof net.minecraft.world.entity.projectile.Projectile proj
                && proj.getOwner() instanceof LivingEntity le) {
            return le;
        }
        return field instanceof LivingEntity le ? le : null;
    }

    private IronsHookBridge() {}
}
