package com.crims.effectiveinstruments.performer;

import com.crims.effectiveinstruments.aura.InstrumentAuraMapping;
import com.crims.effectiveinstruments.aura.MobileInstrumentAuraMapping;
import com.crims.effectiveinstruments.compat.TemporaryPropFilter;
import com.crims.effectiveinstruments.durability.InstrumentDurability;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.core.registries.BuiltInRegistries;

/**
 * 1.7.0: which held stacks an NPC performer may play, per tier (handoff §3, §5).
 * Replaces the per-adapter "GI or EMI namespace" checks, which also admitted
 * Even More Instruments accessories (violin bow, bachi, records, looper).
 *
 * <ul>
 *   <li>Stationary: an instrument in the published stationary mapping, or tagged
 *       {@code effectiveinstruments:instruments} / {@code effective_instruments:instruments}
 *       and not mobile-mapped.</li>
 *   <li>Mobile: an instrument in the published mobile mapping.</li>
 * </ul>
 * A broken stack is never playable.
 */
public final class InstrumentEligibility {

    public static boolean isPlayable(ItemStack stack, PerformerTier tier) {
        if (stack.isEmpty() || InstrumentDurability.isBroken(stack) || TemporaryPropFilter.isTemporaryProp(stack)) return false;
        ResourceLocation id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        if (id == null) return false;
        return tier == PerformerTier.MOBILE ? isMobileInstrument(id) : isStationaryInstrument(stack, id);
    }

    public static boolean isMobileInstrument(ResourceLocation id) {
        return MobileInstrumentAuraMapping.hasMapping(id);
    }

    public static boolean isStationaryInstrument(ItemStack stack, ResourceLocation id) {
        if (InstrumentAuraMapping.getConfig(id) != null) return true;
        if (MobileInstrumentAuraMapping.hasMapping(id)) return false;
        return stack.is(InstrumentDurability.INSTRUMENTS_TAG) || stack.is(InstrumentDurability.INSTRUMENTS_TAG_ALIAS);
    }

    /** The tier a stack belongs to, or {@code null} when it is not a playable instrument. */
    public static PerformerTier tierOf(ItemStack stack) {
        if (isPlayable(stack, PerformerTier.MOBILE)) return PerformerTier.MOBILE;
        if (isPlayable(stack, PerformerTier.STATIONARY)) return PerformerTier.STATIONARY;
        return null;
    }

    private InstrumentEligibility() {}
}
