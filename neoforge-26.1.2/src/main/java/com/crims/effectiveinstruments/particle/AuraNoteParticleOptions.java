package com.crims.effectiveinstruments.particle;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleType;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

public record AuraNoteParticleOptions(float r, float g, float b) implements ParticleOptions {

    public static final MapCodec<AuraNoteParticleOptions> CODEC = RecordCodecBuilder.mapCodec(instance ->
            instance.group(
                    Codec.FLOAT.fieldOf("r").forGetter(AuraNoteParticleOptions::r),
                    Codec.FLOAT.fieldOf("g").forGetter(AuraNoteParticleOptions::g),
                    Codec.FLOAT.fieldOf("b").forGetter(AuraNoteParticleOptions::b)
            ).apply(instance, AuraNoteParticleOptions::new)
    );

    public static final StreamCodec<RegistryFriendlyByteBuf, AuraNoteParticleOptions> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.FLOAT, AuraNoteParticleOptions::r,
            ByteBufCodecs.FLOAT, AuraNoteParticleOptions::g,
            ByteBufCodecs.FLOAT, AuraNoteParticleOptions::b,
            AuraNoteParticleOptions::new
    );

    @Override
    public ParticleType<?> getType() {
        return EIParticleTypes.AURA_NOTE.get();
    }
}
