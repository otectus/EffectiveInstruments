package com.crims.effectiveinstruments.aura;

import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 1.7.0: record of the potion effects Effective Instruments actually placed on
 * targets, per (dimension, target, effect, performer) — handoff §4 "Track actual
 * contributions".
 *
 * <p>A contribution is recorded only when {@code addEffect} accepted it. On a stop
 * or switch the performer's contributions are released: if another performer's
 * unexpired contribution to the same effect survives, the target keeps (or is
 * restored to) the strongest surviving one; otherwise the effect is removed — but
 * only when the instance on the target still looks like ours (same amplifier and
 * ambient flag, remaining duration no longer than our latest refresh plus a small
 * slack). Anything else — a stronger or longer outside effect, a beacon or potion
 * that replaced ours — is left for vanilla expiry. Cleanup resolves the target in
 * the dimension where the effect was applied, so a performer changing dimension
 * still releases what it left behind.
 *
 * <p>Server thread only. Cleared when the server stops.
 */
public final class EffectLedger {

    /** Extra ticks tolerated between our expected expiry and what the target reports. */
    static final int EXPIRY_SLACK_TICKS = 5;

    /** One accepted contribution. */
    public record Contribution(int amplifier, boolean ambient, long expiresAt) {}

    private record TargetKey(ResourceKey<Level> dimension, UUID target) {}

    /** target → effect → performer → contribution */
    private static final Map<TargetKey, Map<Holder<MobEffect>, Map<UUID, Contribution>>> BY_TARGET = new HashMap<>();
    /** performer → targets it contributed to (for fast release). */
    private static final Map<UUID, Set<TargetKey>> BY_PERFORMER = new HashMap<>();

    /**
     * Apply one effect under the overwrite policy and record it when accepted.
     *
     * @return true when the target accepted the effect
     */
    public static boolean apply(UUID performer, LivingEntity target, Holder<MobEffect> effect, int amplifier,
                                int duration, boolean ambient, boolean overwriteAllowed) {
        if (!overwriteAllowed) return false;
        MobEffectInstance instance = new MobEffectInstance(effect, duration, amplifier, ambient, true, true);
        boolean accepted = target.addEffect(instance);
        MobEffectInstance now = target.getEffect(effect);
        // addEffect may merge into an existing instance (e.g. extend a stronger or
        // longer one); only an instance that carries our amplifier is ours to track.
        if (now == null || now.getAmplifier() != amplifier) return false;
        long expiresAt;
        if (accepted) {
            expiresAt = target.level().getGameTime() + now.getDuration();
        } else {
            // Vanilla refuses an equal-strength refresh that is not longer. When the
            // instance already present matches ours (same amplifier and ambient flag,
            // at least as long — e.g. a second musician playing the same aura), our
            // contribution is covered: record it so it survives the other's release.
            if (now.isAmbient() != ambient || now.getDuration() < duration - 1) return false;
            expiresAt = target.level().getGameTime() + duration;
        }
        TargetKey key = new TargetKey(target.level().dimension(), target.getUUID());
        BY_TARGET.computeIfAbsent(key, k -> new HashMap<>())
                .computeIfAbsent(effect, k -> new HashMap<>())
                .put(performer, new Contribution(amplifier, now.isAmbient(), expiresAt));
        BY_PERFORMER.computeIfAbsent(performer, k -> new HashSet<>()).add(key);
        return true;
    }

    /** True when {@code performer} has a recorded contribution of {@code effect} on {@code target}. */
    public static boolean holds(UUID performer, LivingEntity target, Holder<MobEffect> effect) {
        Map<Holder<MobEffect>, Map<UUID, Contribution>> effects =
                BY_TARGET.get(new TargetKey(target.level().dimension(), target.getUUID()));
        if (effects == null) return false;
        Map<UUID, Contribution> byPerf = effects.get(effect);
        return byPerf != null && byPerf.containsKey(performer);
    }

    /** Number of targets a performer currently holds an unexpired contribution on. */
    public static int activeTargetCount(UUID performer, long now) {
        Set<TargetKey> keys = BY_PERFORMER.get(performer);
        if (keys == null) return 0;
        int n = 0;
        for (TargetKey k : keys) {
            Map<Holder<MobEffect>, Map<UUID, Contribution>> effects = BY_TARGET.get(k);
            if (effects == null) continue;
            for (Map<UUID, Contribution> byPerf : effects.values()) {
                Contribution c = byPerf.get(performer);
                if (c != null && c.expiresAt() >= now) {
                    n++;
                    break;
                }
            }
        }
        return n;
    }

    /**
     * Release every contribution of {@code performer} and recompute what survives
     * (see class doc). {@code onlyEffects} limits the release to a set of effects
     * (switch to an aura that still applies the rest); {@code null} releases all.
     */
    public static void release(MinecraftServer server, UUID performer, @Nullable Set<Holder<MobEffect>> onlyEffects) {
        Set<TargetKey> keys = BY_PERFORMER.get(performer);
        if (keys == null || server == null) return;
        for (Iterator<TargetKey> it = keys.iterator(); it.hasNext(); ) {
            TargetKey key = it.next();
            Map<Holder<MobEffect>, Map<UUID, Contribution>> effects = BY_TARGET.get(key);
            if (effects == null) {
                it.remove();
                continue;
            }
            ServerLevel level = server.getLevel(key.dimension());
            Entity entity = level == null ? null : level.getEntity(key.target());
            LivingEntity living = entity instanceof LivingEntity l && l.isAlive() ? l : null;
            boolean stillHolds = false;
            for (Iterator<Map.Entry<Holder<MobEffect>, Map<UUID, Contribution>>> ei = effects.entrySet().iterator(); ei.hasNext(); ) {
                Map.Entry<Holder<MobEffect>, Map<UUID, Contribution>> e = ei.next();
                if (onlyEffects != null && !onlyEffects.contains(e.getKey())) {
                    if (e.getValue().containsKey(performer)) stillHolds = true;
                    continue;
                }
                Contribution mine = e.getValue().remove(performer);
                if (mine == null) continue;
                if (living != null) settle(living, e.getKey(), mine, e.getValue());
                if (e.getValue().isEmpty()) ei.remove();
            }
            if (effects.isEmpty()) BY_TARGET.remove(key);
            if (!stillHolds) it.remove();
        }
        if (keys.isEmpty()) BY_PERFORMER.remove(performer);
    }

    /** After removing {@code mine}: keep, restore or remove the effect on the target. */
    private static void settle(LivingEntity target, Holder<MobEffect> effect, Contribution mine,
                               Map<UUID, Contribution> survivors) {
        long now = target.level().getGameTime();
        MobEffectInstance current = target.getEffect(effect);
        if (current == null) return;
        boolean looksOurs = current.getAmplifier() == mine.amplifier()
                && current.isAmbient() == mine.ambient()
                && now + current.getDuration() <= mine.expiresAt() + EXPIRY_SLACK_TICKS;
        if (!looksOurs) return; // outside or stronger effect: vanilla expiry wins
        Contribution best = null;
        for (Iterator<Contribution> it = survivors.values().iterator(); it.hasNext(); ) {
            Contribution c = it.next();
            if (c.expiresAt() < now) {
                it.remove();
                continue;
            }
            if (best == null || c.amplifier() > best.amplifier()
                    || (c.amplifier() == best.amplifier() && c.expiresAt() > best.expiresAt())) {
                best = c;
            }
        }
        if (best != null && best.amplifier() == current.getAmplifier()
                && best.ambient() == current.isAmbient()) {
            return; // an equal surviving contribution keeps it alive
        }
        target.removeEffect(effect);
        if (best != null) {
            int remaining = (int) Math.max(1, best.expiresAt() - now);
            target.addEffect(new MobEffectInstance(effect, remaining, best.amplifier(), best.ambient(), true, true));
        }
    }

    /** Drop expired contributions (amortised maintenance). */
    public static void pruneExpired(long now) {
        for (Iterator<Map.Entry<TargetKey, Map<Holder<MobEffect>, Map<UUID, Contribution>>>> ti = BY_TARGET.entrySet().iterator(); ti.hasNext(); ) {
            Map.Entry<TargetKey, Map<Holder<MobEffect>, Map<UUID, Contribution>>> t = ti.next();
            for (Iterator<Map<UUID, Contribution>> ei = t.getValue().values().iterator(); ei.hasNext(); ) {
                Map<UUID, Contribution> byPerf = ei.next();
                byPerf.values().removeIf(c -> c.expiresAt() < now);
                if (byPerf.isEmpty()) ei.remove();
            }
            if (t.getValue().isEmpty()) ti.remove();
        }
        for (Iterator<Map.Entry<UUID, Set<TargetKey>>> pi = BY_PERFORMER.entrySet().iterator(); pi.hasNext(); ) {
            Map.Entry<UUID, Set<TargetKey>> p = pi.next();
            p.getValue().removeIf(k -> {
                Map<Holder<MobEffect>, Map<UUID, Contribution>> effects = BY_TARGET.get(k);
                if (effects == null) return true;
                for (Map<UUID, Contribution> byPerf : effects.values()) if (byPerf.containsKey(p.getKey())) return false;
                return true;
            });
            if (p.getValue().isEmpty()) pi.remove();
        }
    }

    /** Diagnostics: (dimension, target) pairs and their contributing performers. */
    public static List<String> describeTarget(LivingEntity target) {
        List<String> out = new ArrayList<>();
        Map<Holder<MobEffect>, Map<UUID, Contribution>> effects = BY_TARGET.get(new TargetKey(target.level().dimension(), target.getUUID()));
        if (effects == null) return out;
        for (Map.Entry<Holder<MobEffect>, Map<UUID, Contribution>> e : effects.entrySet()) {
            out.add(String.valueOf(BuiltInRegistries.MOB_EFFECT.getKey(e.getKey().value()))
                    + " ← " + e.getValue().size() + " performer(s)");
        }
        return out;
    }

    public static int size() {
        return BY_TARGET.size();
    }

    /** Server stopped. */
    public static void clear() {
        BY_TARGET.clear();
        BY_PERFORMER.clear();
    }

    private EffectLedger() {}
}
