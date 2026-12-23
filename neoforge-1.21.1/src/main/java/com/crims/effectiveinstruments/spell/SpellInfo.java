package com.crims.effectiveinstruments.spell;

import net.minecraft.resources.ResourceLocation;

/**
 * Presentation and native timing facts for one spell at one level, as reported by
 * the provider for a baseline caster (no attribute bonuses). Displayed by the UI
 * and diagnostics; the scheduler re-asks the provider with the real performer.
 *
 * @param spellId            registry id
 * @param nameKey            native translation key of the spell name
 * @param iconTexture        native icon resource (referenced at runtime, never copied)
 * @param schoolColor        packed RGB accent of the spell's school
 * @param level              effective (clamped) level
 * @param castTimeTicks      native cast time at this level
 * @param cooldownTicks      native configured cooldown
 * @param nativeRadius       native area radius at this level
 * @param fieldDurationTicks native field lifetime (0 for instant spells)
 * @param manaCost           native mana cost at this level
 */
public record SpellInfo(
        ResourceLocation spellId,
        String nameKey,
        ResourceLocation iconTexture,
        int schoolColor,
        int level,
        int castTimeTicks,
        int cooldownTicks,
        float nativeRadius,
        int fieldDurationTicks,
        int manaCost
) {}
