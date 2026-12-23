package com.crims.effectiveinstruments.compat;

import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NumericTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.neoforged.fml.ModList;

import javax.annotation.Nullable;

/**
 * Zero-dependency filter for temporary display props placed in a villager's hand
 * by MCA Reborn ({@code mca:temporary} DataComponent, e.g. {@code PlayImmersiveMelodyTask}),
 * Townstead ({@code townstead:prop}), or the shared MCA add-on suite
 * ({@code mca_suite:temporary_prop}).
 *
 * <p>Temporary display props must never emit musical auras/spells, play synthetic
 * {@code NpcCue} audio, or suffer durability wear (SE-004 / XM-003).
 */
public final class TemporaryPropFilter {

    /** Townstead 0.8+ display prop marker in {@code CUSTOM_DATA}. */
    public static final String TOWNSTEAD_PROP_KEY = "townstead:prop";
    /** Shared temporary display-prop marker across the MCA add-on suite (XM-003). */
    public static final String SUITE_TEMPORARY_PROP_KEY = "mca_suite:temporary_prop";
    /** MCA temporary equipment marker key. */
    public static final String MCA_TEMPORARY_KEY = "mca:temporary";

    private static final ResourceLocation MCA_TEMPORARY_ID =
            ResourceLocation.fromNamespaceAndPath("mca", "temporary");

    private static volatile boolean mcaComponentChecked;
    @Nullable
    private static volatile DataComponentType<?> mcaTemporaryComponent;

    private TemporaryPropFilter() {
    }

    /** Returns {@code true} when {@code stack} carries a known temporary display-prop marker. */
    public static boolean isTemporaryProp(@Nullable ItemStack stack) {
        if (stack == null || stack.isEmpty()) return false;

        CustomData custom = stack.get(DataComponents.CUSTOM_DATA);
        if (custom != null && (custom.contains(TOWNSTEAD_PROP_KEY)
                || custom.contains(SUITE_TEMPORARY_PROP_KEY)
                || custom.contains(MCA_TEMPORARY_KEY))) {
            if (isTemporaryTag(custom.copyTag())) return true;
        }

        DataComponentType<?> mcaTemp = resolveMcaTemporaryComponent();
        return mcaTemp != null && isTemporaryComponentValue(stack.get(mcaTemp));
    }

    /** Pure {@code CUSTOM_DATA} NBT helper for {@link #isTemporaryProp(ItemStack)} (unit-tested directly). */
    public static boolean isTemporaryTag(@Nullable CompoundTag tag) {
        if (tag == null || tag.isEmpty()) return false;
        return isMarkedFlag(tag, SUITE_TEMPORARY_PROP_KEY)
                || isMarkedFlag(tag, TOWNSTEAD_PROP_KEY)
                || isMarkedFlag(tag, MCA_TEMPORARY_KEY);
    }

    /** Pure DataComponent value helper for {@code mca:temporary} (unit-tested directly). */
    public static boolean isTemporaryComponentValue(@Nullable Object value) {
        return Boolean.TRUE.equals(value);
    }

    private static boolean isMarkedFlag(CompoundTag tag, String key) {
        if (!tag.contains(key)) return false;
        Tag raw = tag.get(key);
        if (raw instanceof NumericTag) {
            return tag.getBoolean(key);
        }
        return raw != null;
    }

    @Nullable
    private static DataComponentType<?> resolveMcaTemporaryComponent() {
        DataComponentType<?> cached = mcaTemporaryComponent;
        if (cached != null) return cached;
        if (mcaComponentChecked) return null;
        try {
            DataComponentType<?> found = BuiltInRegistries.DATA_COMPONENT_TYPE.get(MCA_TEMPORARY_ID);
            if (found != null) {
                mcaTemporaryComponent = found;
                mcaComponentChecked = true;
                return found;
            }
            ModList mods = ModList.get();
            if (mods != null && !mods.isLoaded("mca")) {
                mcaComponentChecked = true;
            }
        } catch (Throwable ignored) {
        }
        return null;
    }
}
