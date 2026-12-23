package com.crims.effectiveinstruments.aura;

import com.crims.effectiveinstruments.data.AuraDataSources;
import net.minecraft.resources.ResourceLocation;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Stationary (Genshin Instruments / Even More Instruments) instrument → aura
 * mapping.
 *
 * <p>1.7.0: the mapping is assembled from layers instead of a generated config
 * file — shipped/datapack files under
 * {@code data/<namespace>/effectiveinstruments/aura/instrument_map/}, then the
 * optional {@code config/effective_instruments/instrument_auras.json} override
 * (server option {@code general.allowConfigOverrides}), then the world's operator
 * edits. Nothing is generated or rewritten on disk; legacy (pre-1.4) override files
 * are interpreted in memory only (see {@link MappingAssembler}). The public query
 * API is unchanged.
 */
public final class InstrumentAuraMapping {

    /**
     * Configuration for a single instrument's aura setup.
     *
     * @param defaultAuraId  the aura "Use instrument default" resolves to
     * @param allowedAuraIds every aura the selector may offer (includes the default)
     */
    public record InstrumentAuraConfig(String defaultAuraId, List<String> allowedAuraIds) {}

    static final MappingTable TABLE = new MappingTable(
            BuffTier.STATIONARY,
            AuraDataSources.Kind.INSTRUMENT_MAP,
            "instrument_auras.json",
            ".instrument_offensive_migration_done",
            List.of(".instrument_unique_assignment_v2_done", ".instrument_unique_assignment_v1_done"),
            ShippedMappings.legacyPre144Stationary());

    public static MappingTable table() {
        return TABLE;
    }

    // --- Queries ---

    @Nullable
    public static String getDefaultAuraId(ResourceLocation instrumentId) {
        MappingAssembler.Entry e = TABLE.get(instrumentId);
        return e != null ? e.defaultId() : null;
    }

    @Nullable
    public static InstrumentAuraConfig getConfig(ResourceLocation instrumentId) {
        MappingAssembler.Entry e = TABLE.get(instrumentId);
        return e == null ? null : new InstrumentAuraConfig(e.defaultId(), e.allowed());
    }

    /** Winning source of an instrument's mapping ("datapack …", "config …", "operator override"). */
    @Nullable
    public static String sourceOf(ResourceLocation instrumentId) {
        MappingAssembler.Entry e = TABLE.get(instrumentId);
        return e == null ? null : e.source();
    }

    /**
     * Auras the stationary selector offers for an instrument (see
     * {@link SelectionRules#allowedIds}): the mapping's allowed list, or for an
     * unmapped instrument every enabled stationary preset shown in the selector.
     */
    public static List<AuraPreset> getAllowedAuras(@Nullable ResourceLocation instrumentId) {
        return AuraRegistry.allowedPresets(BuffTier.STATIONARY, TABLE.view(instrumentId));
    }

    public static int getMappingCount() {
        return TABLE.entries().size();
    }

    /** The published mapping (immutable, ordered). Used by the catalog sync and diagnostics. */
    public static Map<ResourceLocation, InstrumentAuraConfig> all() {
        Map<ResourceLocation, InstrumentAuraConfig> out = new LinkedHashMap<>();
        for (Map.Entry<ResourceLocation, MappingAssembler.Entry> e : TABLE.entries().entrySet()) {
            out.put(e.getKey(), new InstrumentAuraConfig(e.getValue().defaultId(), e.getValue().allowed()));
        }
        return Collections.unmodifiableMap(out);
    }

    /**
     * True iff {@code positiveId} and {@code offensiveId} are a shipped
     * positive/offensive stationary pair. 1.7.0: no longer used to accept a
     * selection outside an instrument's allowed list — the published mapping is
     * authoritative.
     */
    public static boolean isKnownPolarityPair(String positiveId, String offensiveId) {
        if (positiveId == null || offensiveId == null) return false;
        for (ShippedMappings.Pair p : ShippedMappings.stationary().values()) {
            if (p.positive().equals(positiveId) && p.offensive().equals(offensiveId)) return true;
        }
        return false;
    }

    /** Shipped instrument ids (diagnostics, export). */
    public static List<String> shippedInstrumentIds() {
        return new ArrayList<>(ShippedMappings.stationary().keySet());
    }

    private InstrumentAuraMapping() {}
}
