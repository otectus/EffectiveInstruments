package com.crims.effectiveinstruments.network.packet;

import com.crims.effectiveinstruments.EffectiveInstrumentsMod;
import com.crims.effectiveinstruments.aura.AuraAction;
import com.crims.effectiveinstruments.aura.AuraPreset;
import com.crims.effectiveinstruments.aura.AuraRegistry;
import com.crims.effectiveinstruments.aura.BuffTier;
import com.crims.effectiveinstruments.aura.InstrumentAuraMapping;
import com.crims.effectiveinstruments.aura.MobileInstrumentAuraMapping;
import com.crims.effectiveinstruments.aura.Polarity;
import com.crims.effectiveinstruments.client.ClientAuraCatalog;
import com.crims.effectiveinstruments.spell.CatalogResolver;
import com.crims.effectiveinstruments.spell.ProviderStatus;
import com.crims.effectiveinstruments.spell.ResolvedAuraCatalog;
import com.crims.effectiveinstruments.spell.SpellAvailability;
import com.crims.effectiveinstruments.spell.SpellInfo;
import com.crims.effectiveinstruments.spell.SpellProviderMode;
import com.crims.effectiveinstruments.spell.SpellResourceMode;
import io.netty.handler.codec.DecoderException;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

public class SyncAuraCatalogS2CPacket implements CustomPacketPayload {
    public static final Type<SyncAuraCatalogS2CPacket> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(EffectiveInstrumentsMod.MODID, "sync_aura_catalog"));
    public static final StreamCodec<RegistryFriendlyByteBuf, SyncAuraCatalogS2CPacket> STREAM_CODEC =
            StreamCodec.of((buf, msg) -> encode(msg, buf), SyncAuraCatalogS2CPacket::decode);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    static final int MAX_ENTRIES = 512;
    static final int MAX_MAPPINGS = 512;
    static final int MAX_ALLOWED = 64;
    static final int MAX_EFFECTS = 16;
    static final int MAX_ID = 64;
    static final int MAX_KEY = 128;

    /** Native spell presentation/timing for one entry. */
    public record SpellView(ResourceLocation spellId, String nameKey, ResourceLocation icon, int schoolColor,
                            int level, int castTicks, int cooldownTicks, float nativeRadius,
                            int fieldDurationTicks, int manaCost) {}

    /** One legacy effect (tooltip only). */
    public record EffectView(ResourceLocation effectId, int amplifier) {}

    /**
     * One aura as the server resolved it.
     *
     * @param kind         {@link CatalogResolver.Kind} ordinal
     * @param availability {@link SpellAvailability} ordinal
     */
    public record EntryView(String id, Component displayName, Component description, int color,
                            boolean offensive, int tiersMask, boolean enabled, boolean showInSelector,
                            int sortOrder, @Nullable ResourceLocation icon, @Nullable ResourceLocation iconSelected,
                            int kind, int availability, @Nullable ResourceLocation actionSpellId, int actionLevel,
                            @Nullable SpellView spell, List<EffectView> effects) {}

    /** One instrument allow-list. */
    public record MappingView(ResourceLocation instrumentId, String defaultAuraId, List<String> allowed) {}

    private final long revision;
    private final SpellProviderMode mode;
    private final SpellResourceMode resourceMode;
    private final boolean providerInstalled;
    private final boolean providerAvailable;
    private final String providerVersion;
    private final String providerReasonKey;
    private final List<EntryView> entries;
    private final List<MappingView> stationary;
    private final List<MappingView> mobile;

    public SyncAuraCatalogS2CPacket(long revision, SpellProviderMode mode, SpellResourceMode resourceMode,
                                    boolean providerInstalled, boolean providerAvailable, String providerVersion,
                                    String providerReasonKey, List<EntryView> entries,
                                    List<MappingView> stationary, List<MappingView> mobile) {
        this.revision = revision;
        this.mode = mode;
        this.resourceMode = resourceMode;
        this.providerInstalled = providerInstalled;
        this.providerAvailable = providerAvailable;
        this.providerVersion = providerVersion == null ? "" : providerVersion;
        this.providerReasonKey = providerReasonKey == null ? "" : providerReasonKey;
        this.entries = List.copyOf(entries);
        this.stationary = List.copyOf(stationary);
        this.mobile = List.copyOf(mobile);
    }

    public long revision() { return revision; }
    public SpellProviderMode mode() { return mode; }
    public SpellResourceMode resourceMode() { return resourceMode; }
    public boolean providerInstalled() { return providerInstalled; }
    public boolean providerAvailable() { return providerAvailable; }
    public String providerVersion() { return providerVersion; }
    public String providerReasonKey() { return providerReasonKey; }
    public List<EntryView> entries() { return entries; }
    public List<MappingView> stationary() { return stationary; }
    public List<MappingView> mobile() { return mobile; }

    /** Snapshot the published server registry. Server thread. */
    public static SyncAuraCatalogS2CPacket fromServer() {
        ResolvedAuraCatalog catalog = AuraRegistry.catalog();
        ProviderStatus status = catalog.providerStatus();
        List<EntryView> entries = new ArrayList<>();
        for (AuraPreset p : AuraRegistry.getAllPresets()) {
            if (entries.size() >= MAX_ENTRIES) break;
            Optional<ResolvedAuraCatalog.Entry> entry = catalog.get(p.id());
            int kind = entry.map(e -> e.resolution().kind().ordinal())
                    .orElse(p.isSpell() ? CatalogResolver.Kind.CUSTOM_SPELL.ordinal() : CatalogResolver.Kind.LEGACY.ordinal());
            int availability = entry.map(e -> e.resolution().availability().ordinal())
                    .orElse(p.isSpell() ? SpellAvailability.PROVIDER_UNAVAILABLE.ordinal() : SpellAvailability.AVAILABLE.ordinal());
            SpellView spell = null;
            SpellInfo info = entry.map(ResolvedAuraCatalog.Entry::spell).orElse(null);
            if (info != null) {
                spell = new SpellView(info.spellId(), info.nameKey(), info.iconTexture(), info.schoolColor(),
                        info.level(), info.castTimeTicks(), info.cooldownTicks(), info.nativeRadius(),
                        info.fieldDurationTicks(), info.manaCost());
            }
            List<EffectView> effects = new ArrayList<>();
            for (AuraPreset.EffectEntry e : p.effects()) {
                if (effects.size() >= MAX_EFFECTS) break;
                ResourceLocation key = BuiltInRegistries.MOB_EFFECT.getKey(e.effect().value());
                if (key != null) effects.add(new EffectView(key, e.amplifier()));
            }
            AuraAction.SpellCast action = p.spellAction();
            int tiers = (p.supports(BuffTier.STATIONARY) ? 1 : 0) | (p.supports(BuffTier.MOBILE) ? 2 : 0);
            entries.add(new EntryView(p.id(), p.displayName(), p.description(), p.color(), p.isOffensive(),
                    tiers, p.enabled(), p.showInSelector(), p.sortOrder(), p.iconTexture(), p.selectedIconTexture(),
                    kind, availability, action == null ? null : action.spellId(),
                    action == null ? 0 : action.spellLevel(), spell, effects));
        }
        List<MappingView> stationary = new ArrayList<>();
        for (Map.Entry<ResourceLocation, InstrumentAuraMapping.InstrumentAuraConfig> e : InstrumentAuraMapping.all().entrySet()) {
            if (stationary.size() >= MAX_MAPPINGS) break;
            stationary.add(new MappingView(e.getKey(), e.getValue().defaultAuraId(),
                    bounded(e.getValue().allowedAuraIds())));
        }
        List<MappingView> mobile = new ArrayList<>();
        for (Map.Entry<ResourceLocation, MobileInstrumentAuraMapping.MobileAuraConfig> e : MobileInstrumentAuraMapping.all().entrySet()) {
            if (mobile.size() >= MAX_MAPPINGS) break;
            mobile.add(new MappingView(e.getKey(), e.getValue().defaultAuraId(),
                    bounded(e.getValue().allowedAuraIds())));
        }
        return new SyncAuraCatalogS2CPacket(AuraRegistry.revision(), catalog.mode(), catalog.resourceMode(),
                status.installed(), status.available(), status.version(), status.reasonKey(),
                entries, stationary, mobile);
    }

    private static List<String> bounded(List<String> ids) {
        return ids.size() > MAX_ALLOWED ? ids.subList(0, MAX_ALLOWED) : ids;
    }

    // --- Codec ---

    public static void encode(SyncAuraCatalogS2CPacket msg, RegistryFriendlyByteBuf buf) {
        buf.writeVarLong(msg.revision);
        buf.writeByte(msg.mode.ordinal());
        buf.writeByte(msg.resourceMode.ordinal());
        buf.writeBoolean(msg.providerInstalled);
        buf.writeBoolean(msg.providerAvailable);
        buf.writeUtf(msg.providerVersion, MAX_ID);
        buf.writeUtf(msg.providerReasonKey, MAX_KEY);
        buf.writeVarInt(msg.entries.size());
        for (EntryView e : msg.entries) {
            buf.writeUtf(e.id(), MAX_ID);
            ComponentSerialization.TRUSTED_STREAM_CODEC.encode(buf, e.displayName());
            ComponentSerialization.TRUSTED_STREAM_CODEC.encode(buf, e.description());
            buf.writeInt(e.color());
            buf.writeBoolean(e.offensive());
            buf.writeByte(e.tiersMask());
            buf.writeBoolean(e.enabled());
            buf.writeBoolean(e.showInSelector());
            buf.writeVarInt(e.sortOrder());
            writeOptionalRl(buf, e.icon());
            writeOptionalRl(buf, e.iconSelected());
            buf.writeByte(e.kind());
            buf.writeByte(e.availability());
            writeOptionalRl(buf, e.actionSpellId());
            buf.writeVarInt(e.actionLevel());
            buf.writeBoolean(e.spell() != null);
            if (e.spell() != null) {
                SpellView s = e.spell();
                buf.writeResourceLocation(s.spellId());
                buf.writeUtf(s.nameKey(), MAX_KEY);
                buf.writeResourceLocation(s.icon());
                buf.writeInt(s.schoolColor());
                buf.writeVarInt(s.level());
                buf.writeVarInt(s.castTicks());
                buf.writeVarInt(s.cooldownTicks());
                buf.writeFloat(s.nativeRadius());
                buf.writeVarInt(s.fieldDurationTicks());
                buf.writeVarInt(s.manaCost());
            }
            buf.writeVarInt(e.effects().size());
            for (EffectView ef : e.effects()) {
                buf.writeResourceLocation(ef.effectId());
                buf.writeByte(ef.amplifier());
            }
        }
        writeMappings(buf, msg.stationary);
        writeMappings(buf, msg.mobile);
    }

    public static SyncAuraCatalogS2CPacket decode(RegistryFriendlyByteBuf buf) {
        long revision = buf.readVarLong();
        SpellProviderMode mode = enumOf(SpellProviderMode.values(), buf.readByte());
        SpellResourceMode resourceMode = enumOf(SpellResourceMode.values(), buf.readByte());
        boolean installed = buf.readBoolean();
        boolean available = buf.readBoolean();
        String version = buf.readUtf(MAX_ID);
        String reasonKey = buf.readUtf(MAX_KEY);
        int n = boundedCount(buf.readVarInt(), MAX_ENTRIES, "entries");
        List<EntryView> entries = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            String id = buf.readUtf(MAX_ID);
            Component name = ComponentSerialization.TRUSTED_STREAM_CODEC.decode(buf);
            Component desc = ComponentSerialization.TRUSTED_STREAM_CODEC.decode(buf);
            int color = buf.readInt();
            boolean offensive = buf.readBoolean();
            int tiers = buf.readByte() & 3;
            boolean enabled = buf.readBoolean();
            boolean show = buf.readBoolean();
            int sort = buf.readVarInt();
            ResourceLocation icon = readOptionalRl(buf);
            ResourceLocation iconSel = readOptionalRl(buf);
            int kind = boundedOrdinal(buf.readByte(), CatalogResolver.Kind.values().length, "kind");
            int availability = boundedOrdinal(buf.readByte(), SpellAvailability.values().length, "availability");
            ResourceLocation actionSpell = readOptionalRl(buf);
            int actionLevel = buf.readVarInt();
            SpellView spell = null;
            if (buf.readBoolean()) {
                spell = new SpellView(buf.readResourceLocation(), buf.readUtf(MAX_KEY), buf.readResourceLocation(),
                        buf.readInt(), buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), finite(buf.readFloat()),
                        buf.readVarInt(), buf.readVarInt());
            }
            int ne = boundedCount(buf.readVarInt(), MAX_EFFECTS, "effects");
            List<EffectView> effects = new ArrayList<>(ne);
            for (int j = 0; j < ne; j++) {
                effects.add(new EffectView(buf.readResourceLocation(), Math.max(0, Math.min(255, buf.readByte()))));
            }
            entries.add(new EntryView(id, name, desc, color, offensive, tiers, enabled, show, sort, icon, iconSel,
                    kind, availability, actionSpell, actionLevel, spell, effects));
        }
        List<MappingView> stationary = readMappings(buf);
        List<MappingView> mobile = readMappings(buf);
        return new SyncAuraCatalogS2CPacket(revision, mode, resourceMode, installed, available, version, reasonKey,
                entries, stationary, mobile);
    }

    public static void handle(SyncAuraCatalogS2CPacket msg, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (FMLEnvironment.dist.isClient()) ClientAuraCatalog.accept(msg);
        });
    }

    private static void writeMappings(FriendlyByteBuf buf, List<MappingView> mappings) {
        buf.writeVarInt(mappings.size());
        for (MappingView m : mappings) {
            buf.writeResourceLocation(m.instrumentId());
            buf.writeUtf(m.defaultAuraId(), MAX_ID);
            buf.writeVarInt(m.allowed().size());
            for (String id : m.allowed()) buf.writeUtf(id, MAX_ID);
        }
    }

    private static List<MappingView> readMappings(FriendlyByteBuf buf) {
        int n = boundedCount(buf.readVarInt(), MAX_MAPPINGS, "mappings");
        List<MappingView> out = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            ResourceLocation instrument = buf.readResourceLocation();
            String def = buf.readUtf(MAX_ID);
            int na = boundedCount(buf.readVarInt(), MAX_ALLOWED, "allowed");
            List<String> allowed = new ArrayList<>(na);
            for (int j = 0; j < na; j++) allowed.add(buf.readUtf(MAX_ID));
            out.add(new MappingView(instrument, def, allowed));
        }
        return out;
    }

    private static void writeOptionalRl(FriendlyByteBuf buf, @Nullable ResourceLocation rl) {
        buf.writeBoolean(rl != null);
        if (rl != null) buf.writeResourceLocation(rl);
    }

    @Nullable
    private static ResourceLocation readOptionalRl(FriendlyByteBuf buf) {
        return buf.readBoolean() ? buf.readResourceLocation() : null;
    }

    static int boundedCount(int n, int max, String what) {
        if (n < 0 || n > max) throw new DecoderException("EI catalog: " + what + " count " + n + " outside 0.." + max);
        return n;
    }

    private static int boundedOrdinal(int v, int size, String what) {
        if (v < 0 || v >= size) throw new DecoderException("EI catalog: invalid " + what + " " + v);
        return v;
    }

    private static <E extends Enum<E>> E enumOf(E[] values, int ordinal) {
        if (ordinal < 0 || ordinal >= values.length) throw new DecoderException("EI catalog: invalid enum " + ordinal);
        return values[ordinal];
    }

    private static float finite(float f) {
        return Float.isFinite(f) && f >= 0 ? Math.min(f, 256f) : 0f;
    }

    /** Polarity helper for client-side reconstruction. */
    public static Polarity polarityOf(EntryView e) {
        return e.offensive() ? Polarity.NEGATIVE : Polarity.POSITIVE;
    }
}
