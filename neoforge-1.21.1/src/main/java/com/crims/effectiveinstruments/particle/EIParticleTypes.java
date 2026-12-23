package com.crims.effectiveinstruments.particle;

import com.crims.effectiveinstruments.EffectiveInstrumentsMod;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.particles.ParticleType;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

public class EIParticleTypes {
    public static final DeferredRegister<ParticleType<?>> PARTICLE_TYPES =
            DeferredRegister.create(Registries.PARTICLE_TYPE, EffectiveInstrumentsMod.MODID);

    public static final DeferredHolder<ParticleType<?>, ParticleType<AuraNoteParticleOptions>> AURA_NOTE =
            PARTICLE_TYPES.register("aura_note", () -> new ParticleType<>(false) {
                @Override
                public MapCodec<AuraNoteParticleOptions> codec() {
                    return AuraNoteParticleOptions.CODEC;
                }

                @Override
                public StreamCodec<? super RegistryFriendlyByteBuf, AuraNoteParticleOptions> streamCodec() {
                    return AuraNoteParticleOptions.STREAM_CODEC;
                }
            });
}
