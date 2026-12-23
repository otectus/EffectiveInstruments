package com.crims.effectiveinstruments.compat.irons_spellbooks;

import com.crims.effectiveinstruments.EffectiveInstrumentsMod;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;

import javax.annotation.Nullable;
import java.util.ArrayDeque;
import java.util.Iterator;
import java.util.Set;
import java.util.UUID;

/**
 * Server-thread scoped context stack around native code EI drives. The hooks under
 * {@code mixin/} consult it so they only ever act on <em>EI-originated</em> calls;
 * outside a scope (or a marked EI entity) native behavior is untouched.
 *
 * <ul>
 *   <li>{@link Kind#CAST} — the committed native {@code onCast} of one EI cast.</li>
 *   <li>{@link Kind#PULSE} — one {@code checkHits} pulse of an EI-owned persistent field.</li>
 *   <li>{@link Kind#CHILD_SPAWN} — an EI-owned field creating its child entity
 *       (Poison Splash → Poison Cloud); the child joins the same family.</li>
 *   <li>{@link Kind#PRESENTATION} — an EI-owned field's own tick (native particles,
 *       sounds, camera shake), for presentation limits only.</li>
 * </ul>
 *
 * <p>Scopes are popped in {@code finally} blocks; an end-of-tick sanity pass
 * ({@link #sanitize}) drops anything a native exception left behind so a stale
 * scope can never capture a later, ordinary call.
 */
final class IronsCastScope {

    enum Kind { CAST, PULSE, CHILD_SPAWN, PRESENTATION }

    /**
     * @param kind                    scope kind
     * @param family                  field family for persistent spells (null for instant casts)
     * @param caster                  performer entity (native caster / field owner)
     * @param support                 positive (support) vs offensive policy
     * @param admitted                admitted target UUIDs for this cast / pulse
     * @param subject                 field entity for PULSE / CHILD_SPAWN / PRESENTATION
     * @param adapter                 reviewed adapter of the spell
     * @param suppressTransformations native mob transformations are suppressed
     */
    record Scope(Kind kind, @Nullable IronsFieldRegistry.Family family, LivingEntity caster, boolean support,
                 Set<UUID> admitted, @Nullable Entity subject, NativeSpellAdapter adapter,
                 boolean suppressTransformations) {

        boolean admits(Entity target) {
            return admitted.contains(target.getUUID());
        }
    }

    private static final ArrayDeque<Scope> STACK = new ArrayDeque<>();

    static Scope push(Scope scope) {
        STACK.push(scope);
        return scope;
    }

    static void pop(Scope scope) {
        if (STACK.peek() == scope) {
            STACK.pop();
            return;
        }
        // Out-of-order pop: remove exactly this scope, keep the rest.
        boolean removed = STACK.removeFirstOccurrence(scope);
        if (removed) {
            EffectiveInstrumentsMod.LOGGER.warn("EI spell scope popped out of order ({}); stack repaired", scope.kind());
        }
    }

    @Nullable
    static Scope current() {
        return STACK.peek();
    }

    /** Innermost CAST scope, or null. */
    @Nullable
    static Scope currentCast() {
        for (Scope s : STACK) {
            if (s.kind() == Kind.CAST) return s;
        }
        return null;
    }

    /** Innermost scope of {@code kind} whose subject is {@code entity}. */
    @Nullable
    static Scope forSubject(Kind kind, Entity entity) {
        for (Scope s : STACK) {
            if (s.kind() == kind && s.subject() == entity) return s;
        }
        return null;
    }

    /** Innermost scope that spawns into a family (CAST of a field spell, or CHILD_SPAWN). */
    @Nullable
    static Scope currentSpawnScope() {
        for (Scope s : STACK) {
            if ((s.kind() == Kind.CAST || s.kind() == Kind.CHILD_SPAWN) && s.family() != null) return s;
        }
        return null;
    }

    /** Any EI scope at all (presentation limits apply inside every kind). */
    static boolean active() {
        return !STACK.isEmpty();
    }

    /** End-of-tick safety net: no scope may survive past the tick that opened it. */
    static void sanitize() {
        if (STACK.isEmpty()) return;
        EffectiveInstrumentsMod.LOGGER.warn("EI spell scope stack not empty at end of tick ({} left); clearing", STACK.size());
        Iterator<Scope> it = STACK.iterator();
        while (it.hasNext()) {
            it.next();
            it.remove();
        }
    }

    static int depth() {
        return STACK.size();
    }

    private IronsCastScope() {}
}
