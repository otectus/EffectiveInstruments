package com.crims.effectiveinstruments.compat;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NumericTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.item.ItemStack;

import javax.annotation.Nullable;

/**
 * Zero-dependency filter for temporary display props placed in a villager's hand
 * by MCA Reborn, Townstead ({@code townstead:prop}), or the shared MCA add-on suite
 * ({@code mca_suite:temporary_prop}).
 *
 * <p>Temporary display props must never emit musical auras/spells, play synthetic
 * {@code NpcCue} audio, or suffer durability wear.
 */
public final class TemporaryPropFilter {

    /** Townstead 0.8+ display prop marker. */
    public static final String TOWNSTEAD_PROP_KEY = "townstead:prop";
    /** Shared temporary display-prop marker across the MCA add-on suite (XM-003). */
    public static final String SUITE_TEMPORARY_PROP_KEY = "mca_suite:temporary_prop";
    /** MCA temporary equipment marker. */
    public static final String MCA_TEMPORARY_KEY = "mca:temporary";

    private TemporaryPropFilter() {
    }

    /** Returns {@code true} when {@code stack} carries a known temporary display-prop marker. */
    public static boolean isTemporaryProp(@Nullable ItemStack stack) {
        if (stack == null || stack.isEmpty() || !stack.hasTag()) return false;
        return isTemporaryTag(stack.getTag());
    }

    /** Pure NBT helper for {@link #isTemporaryProp(ItemStack)} (unit-tested directly). */
    public static boolean isTemporaryTag(@Nullable CompoundTag tag) {
        if (tag == null || tag.isEmpty()) return false;
        return isMarkedFlag(tag, SUITE_TEMPORARY_PROP_KEY)
                || isMarkedFlag(tag, TOWNSTEAD_PROP_KEY)
                || isMarkedFlag(tag, MCA_TEMPORARY_KEY);
    }

    private static boolean isMarkedFlag(CompoundTag tag, String key) {
        if (!tag.contains(key)) return false;
        Tag raw = tag.get(key);
        if (raw instanceof NumericTag) {
            return tag.getBoolean(key);
        }
        return raw != null;
    }
}
