package com.crims.effectiveinstruments.durability;

import com.crims.effectiveinstruments.EffectiveInstrumentsMod;
import com.mojang.serialization.Codec;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.codec.ByteBufCodecs;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * 1.7.1 NeoForge data components: replaces the Forge 1.20.1 stack-NBT {@code EIDurability}
 * key with a persisted, network-synced {@link DataComponentType}. Legacy stacks carrying
 * {@code DataComponents.CUSTOM_DATA} {@code "EIDurability"} migrate transparently on read.
 */
public final class EIDataComponents {

    public static final DeferredRegister.DataComponents DATA_COMPONENTS =
            DeferredRegister.createDataComponents(Registries.DATA_COMPONENT_TYPE, EffectiveInstrumentsMod.MODID);

    public static final DeferredHolder<DataComponentType<?>, DataComponentType<Integer>> DURABILITY =
            DATA_COMPONENTS.registerComponentType("durability", builder -> builder
                    .persistent(Codec.INT)
                    .networkSynchronized(ByteBufCodecs.VAR_INT));

    private EIDataComponents() {}
}
