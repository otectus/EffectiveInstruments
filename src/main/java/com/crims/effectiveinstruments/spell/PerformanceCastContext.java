package com.crims.effectiveinstruments.spell;

import com.crims.effectiveinstruments.aura.AuraAction;
import com.crims.effectiveinstruments.aura.Polarity;
import com.crims.effectiveinstruments.aura.TargetingProfile;
import com.crims.effectiveinstruments.performer.IAuraPerformer;
import com.crims.effectiveinstruments.performer.PerformerTier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

import javax.annotation.Nullable;
import java.util.UUID;

/**
 * Immutable description of one committed musical cast, handed by the scheduler to
 * the provider. Identifies the exact EI cast (its {@link #castToken}) so the
 * provider can tag the entities it produces and re-establish the same policy when
 * those entities later act on their own.
 *
 * @param castToken               unique id of this cast
 * @param performer               performing entity (player or NPC)
 * @param ownerUuid               controlling player, if any
 * @param dimension               dimension the cast must stay in
 * @param auraId                  EI aura id
 * @param action                  effective spell action
 * @param tier                    stationary or mobile
 * @param polarity                positive (support) or negative (offensive)
 * @param catalogRevision         registry revision the cast was resolved against
 * @param profile                 EI category profile + cap for this tier/polarity/performer
 * @param radiusCap               EI's restriction of the native area in blocks; the
 *                                provider uses {@code min(native, radiusCap)}
 * @param resourceMode            resource policy
 * @param respectSharedCooldowns  update and honor the native per-player spell cooldown
 * @param allowMobTransformations allow native mob transformations (Shockwave creeper charge)
 * @param maxOwnedEntities        cap on EI-owned native entities for this performer
 * @param maxFieldFamilies        cap on concurrent EI field families for this performer
 * @param gameTime                commit tick (overworld game time)
 * @param commitReservation       run exactly once, immediately before native side effects
 */
public record PerformanceCastContext(
        UUID castToken,
        IAuraPerformer performer,
        @Nullable UUID ownerUuid,
        ResourceKey<Level> dimension,
        String auraId,
        AuraAction.SpellCast action,
        PerformerTier tier,
        Polarity polarity,
        long catalogRevision,
        TargetingProfile profile,
        float radiusCap,
        SpellResourceMode resourceMode,
        boolean respectSharedCooldowns,
        boolean allowMobTransformations,
        int maxOwnedEntities,
        int maxFieldFamilies,
        long gameTime,
        Runnable commitReservation
) {
    public boolean support() {
        return polarity == Polarity.POSITIVE;
    }
}
