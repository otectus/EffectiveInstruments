package com.crims.effectiveinstruments.aura;

import com.crims.effectiveinstruments.data.AuraDataSources;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;

import javax.annotation.Nullable;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Immersive Melodies instrument → mobile-tier aura mapping. Mirrors
 * {@link InstrumentAuraMapping}; 1.7.0 assembles it from
 * {@code data/<namespace>/effectiveinstruments/aura/mobile_instrument_map/}, the
 * optional {@code config/effective_instruments/mobile_instrument_auras.json}
 * override and the world's operator edits.
 */
public final class MobileInstrumentAuraMapping {

    /** Mobile-tier aura config for a single instrument. */
    public record MobileAuraConfig(String defaultAuraId, List<String> allowedAuraIds) {}

    static final MappingTable TABLE = new MappingTable(
            BuffTier.MOBILE,
            AuraDataSources.Kind.MOBILE_INSTRUMENT_MAP,
            "mobile_instrument_auras.json",
            ".mobile_instrument_offensive_migration_done",
            List.of(),
            Map.of());

    public static MappingTable table() {
        return TABLE;
    }

    /** True if {@code instrumentId} has a published mobile mapping. */
    public static boolean hasMapping(ResourceLocation instrumentId) {
        return TABLE.get(instrumentId) != null;
    }

    /** True when {@code a} and {@code b} are the two halves of a shipped mobile pair, in either order. */
    public static boolean isKnownPolarityPair(String a, String b) {
        if (a == null || b == null || a.equals(b)) return false;
        for (ShippedMappings.Pair p : ShippedMappings.mobile().values()) {
            if ((p.positive().equals(a) && p.offensive().equals(b))
                    || (p.positive().equals(b) && p.offensive().equals(a))) return true;
        }
        return false;
    }

    /** The instrument's default mobile aura, or {@code null} (unmapped / unusable). */
    @Nullable
    public static AuraPreset resolve(ResourceLocation instrumentId) {
        MappingAssembler.Entry e = TABLE.get(instrumentId);
        if (e == null) return null;
        return AuraRegistry.getById(e.defaultId())
                .filter(AuraPreset::enabled)
                .filter(p -> p.supports(BuffTier.MOBILE))
                .orElse(null);
    }

    /**
     * The mobile aura a performer's stored choice resolves to for an instrument
     * ({@link SelectionRules#resolve}): an explicit allowed choice, the mapping
     * default, or {@code null} for Off / unmapped-without-choice / unusable.
     *
     * @param server live server (selections live on the overworld); {@code null} ignores stored choices
     */
    @Nullable
    public static AuraPreset resolveFor(@Nullable MinecraftServer server, UUID performerId, ResourceLocation instrumentId) {
        String id = AuraRegistry.resolveSelection(server, performerId, BuffTier.MOBILE, instrumentId).auraId();
        return id == null ? null : AuraRegistry.getById(id).orElse(null);
    }

    @Nullable
    public static MobileAuraConfig getConfig(ResourceLocation instrumentId) {
        MappingAssembler.Entry e = TABLE.get(instrumentId);
        return e == null ? null : new MobileAuraConfig(e.defaultId(), e.allowed());
    }

    /** Winning source of an instrument's mobile mapping. */
    @Nullable
    public static String sourceOf(ResourceLocation instrumentId) {
        MappingAssembler.Entry e = TABLE.get(instrumentId);
        return e == null ? null : e.source();
    }

    /** Auras the IM selector offers for an instrument (see {@link SelectionRules#allowedIds}). */
    public static List<AuraPreset> getAllowedAuras(@Nullable ResourceLocation instrumentId) {
        if (instrumentId == null) return List.of();
        return AuraRegistry.allowedPresets(BuffTier.MOBILE, TABLE.view(instrumentId));
    }

    public static int getMappingCount() {
        return TABLE.entries().size();
    }

    /** The published mapping (immutable, ordered). */
    public static Map<ResourceLocation, MobileAuraConfig> all() {
        Map<ResourceLocation, MobileAuraConfig> out = new LinkedHashMap<>();
        for (Map.Entry<ResourceLocation, MappingAssembler.Entry> e : TABLE.entries().entrySet()) {
            out.put(e.getKey(), new MobileAuraConfig(e.getValue().defaultId(), e.getValue().allowed()));
        }
        return Collections.unmodifiableMap(out);
    }

    private MobileInstrumentAuraMapping() {}
}
