package com.crims.effectiveinstruments.spell;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;

import javax.annotation.Nullable;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Extension point between EI's provider-neutral performance scheduler and an
 * optional spell mod. The only shipped implementation lives entirely under
 * {@code compat/irons_spellbooks/}; common code sees this interface and nothing
 * else.
 *
 * <p>Contract highlights (see {@code docs/irons-spellbooks-compat.md}):
 * <ul>
 *   <li>{@link #check} validates registry identity (never the "none" fallback),
 *       reviewed-adapter presence, enable state and legal levels. Registry
 *       resolution alone never certifies an arbitrary addon spell.</li>
 *   <li>{@link #execute} performs one native cast per call, honoring native
 *       pre-cast/on-cast events, shared cooldowns and resource policy, restricting
 *       native target selection to EI's admitted set, and running
 *       {@link PerformanceCastContext#commitReservation} exactly once before any
 *       side effect. It never cancels or overwrites an ordinary native cast.</li>
 *   <li>All methods are called on the logical server thread.</li>
 * </ul>
 */
public interface SpellProvider {

    /** Provider id, e.g. {@code irons_spellbooks}. */
    String id();

    ProviderStatus status();

    SpellCheck check(ResourceLocation spellId, int requestedLevel);

    /** Presentation/timing facts for a baseline caster, or the given caster when non-null. */
    Optional<SpellInfo> describe(ResourceLocation spellId, int level, @Nullable LivingEntity caster);

    /** True while the entity is casting an ordinary native spell (EI defers, never interrupts). */
    boolean isCastingNatively(LivingEntity entity);

    /** Remaining native shared cooldown of {@code spellId} for this player, in ticks (0 = ready). */
    int nativeCooldownRemaining(ServerPlayer player, ResourceLocation spellId);

    /** Effective cooldown EI's own ledger applies for this caster (native configured value + attributes). */
    int effectiveCooldownTicks(ResourceLocation spellId, LivingEntity caster);

    /** Native effective cast time for this caster — the minimum musical warmup. */
    int nativeCastTicks(ResourceLocation spellId, int level, LivingEntity caster);

    /** Native area radius for this caster at this level. */
    float nativeRadius(ResourceLocation spellId, int level, LivingEntity caster);

    CastResult execute(PerformanceCastContext context);

    /** Remove the performer's EI-owned native entities. */
    void stopPerformer(UUID performerId, StopReason reason);

    /** Remove every EI-owned native entity (reload, server stop). */
    void stopAll(StopReason reason);

    FieldStats fieldStats(UUID performerId);

    /** Bounded operator diagnostics; {@code performerId} narrows to one performer. */
    List<String> diagnostics(@Nullable UUID performerId);
}
