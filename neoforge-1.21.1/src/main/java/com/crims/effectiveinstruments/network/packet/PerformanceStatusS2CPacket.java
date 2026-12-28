package com.crims.effectiveinstruments.network.packet;

import com.crims.effectiveinstruments.EffectiveInstrumentsMod;
import com.crims.effectiveinstruments.client.ClientPerformanceStatus;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import javax.annotation.Nullable;

public class PerformanceStatusS2CPacket implements CustomPacketPayload {
    public static final Type<PerformanceStatusS2CPacket> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(EffectiveInstrumentsMod.MODID, "performance_status"));
    public static final StreamCodec<RegistryFriendlyByteBuf, PerformanceStatusS2CPacket> STREAM_CODEC =
            StreamCodec.of((buf, msg) -> encode(msg, buf), PerformanceStatusS2CPacket::decode);

    /** What the player's performance is doing. */
    public enum Phase {
        /** Nothing open or playing. */
        IDLE,
        /** Aura set to Off: the instrument plays, no aura. */
        PRACTICE,
        /** An aura is chosen but not enough notes yet. */
        WAITING,
        /** The aura is running. */
        ACTIVE,
        /** Mobile tier paused because the stationary tier is active. */
        SUPPRESSED,
        /** The played instrument is broken. */
        BROKEN,
        /** The server switched auras off (general.enabled). */
        DISABLED,
        /** This instrument has no aura (no mapping and no choice, or its default is unusable). */
        NO_AURA,
        /** 1.8.0: waiting for the ordered note pattern (notes = matched steps, threshold = pattern length). */
        WAITING_PATTERN,
        /** 1.8.0: pattern required, but current backend path is unverified/activity-only (e.g. autoplay). */
        PATTERN_UNSUPPORTED
    }

    public final Phase phase;
    public final boolean mobile;
    @Nullable public final ResourceLocation instrumentId;
    @Nullable public final String auraId;
    public final boolean offensive;
    public final int notes;
    public final int threshold;
    public final int targets;

    public PerformanceStatusS2CPacket(Phase phase, boolean mobile, @Nullable ResourceLocation instrumentId,
                                      @Nullable String auraId, boolean offensive, int notes, int threshold, int targets) {
        this.phase = phase;
        this.mobile = mobile;
        this.instrumentId = instrumentId;
        this.auraId = auraId;
        this.offensive = offensive;
        this.notes = notes;
        this.threshold = threshold;
        this.targets = targets;
    }

    public static void encode(PerformanceStatusS2CPacket m, FriendlyByteBuf buf) {
        buf.writeByte(m.phase.ordinal());
        buf.writeBoolean(m.mobile);
        buf.writeBoolean(m.instrumentId != null);
        if (m.instrumentId != null) buf.writeResourceLocation(m.instrumentId);
        buf.writeUtf(m.auraId == null ? "" : m.auraId, 64);
        buf.writeBoolean(m.offensive);
        buf.writeVarInt(m.notes);
        buf.writeVarInt(m.threshold);
        buf.writeVarInt(m.targets);
    }

    public static PerformanceStatusS2CPacket decode(FriendlyByteBuf buf) {
        int p = buf.readByte();
        Phase[] phases = Phase.values();
        Phase phase = p >= 0 && p < phases.length ? phases[p] : Phase.IDLE;
        boolean mobile = buf.readBoolean();
        ResourceLocation inst = buf.readBoolean() ? buf.readResourceLocation() : null;
        String aura = buf.readUtf(64);
        boolean offensive = buf.readBoolean();
        int notes = Math.max(0, Math.min(999, buf.readVarInt()));
        int threshold = Math.max(0, Math.min(999, buf.readVarInt()));
        int targets = Math.max(0, Math.min(9999, buf.readVarInt()));
        return new PerformanceStatusS2CPacket(phase, mobile, inst, aura.isEmpty() ? null : aura, offensive, notes, threshold, targets);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(PerformanceStatusS2CPacket msg, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (FMLEnvironment.dist.isClient()) ClientPerformanceStatus.accept(msg);
        });
    }

    /** Value equality for change detection. */
    public boolean sameAs(@Nullable PerformanceStatusS2CPacket o) {
        return o != null && phase == o.phase && mobile == o.mobile && java.util.Objects.equals(instrumentId, o.instrumentId)
                && java.util.Objects.equals(auraId, o.auraId) && offensive == o.offensive && notes == o.notes
                && threshold == o.threshold && targets == o.targets;
    }
}
