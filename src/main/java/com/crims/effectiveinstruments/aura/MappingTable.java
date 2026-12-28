package com.crims.effectiveinstruments.aura;

import com.crims.effectiveinstruments.EffectiveInstrumentsMod;
import com.crims.effectiveinstruments.config.EIServerConfig;
import com.crims.effectiveinstruments.data.AuraDataSources;
import com.crims.effectiveinstruments.data.WorldMappingOverrides;
import com.crims.effectiveinstruments.util.ConfigIO;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.fml.loading.FMLPaths;

import javax.annotation.Nullable;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * 1.7.0: one tier's published instrument → aura mapping plus the layers that
 * produced it (datapacks → config override file → world operator edits; see
 * {@link MappingAssembler}). {@link InstrumentAuraMapping} and
 * {@link MobileInstrumentAuraMapping} keep their public API and delegate here.
 */
public final class MappingTable {

    /** Published state: instrument → entry (with its winning source). */
    public record Published(Map<ResourceLocation, MappingAssembler.Entry> entries) {
        static final Published EMPTY = new Published(Map.of());
    }

    /** A candidate built during a registry rebuild, published only on commit. */
    public record Candidate(BuffTier tier, Map<ResourceLocation, MappingAssembler.Entry> entries) {}

    private final BuffTier tier;
    private final AuraDataSources.Kind datapackKind;
    private final String configFileName;
    private final String offensiveMarker;
    private final List<String> uniqueMarkers;
    private final Map<String, String> legacySharedDefaults;
    private volatile Published published = Published.EMPTY;

    MappingTable(BuffTier tier, AuraDataSources.Kind datapackKind, String configFileName,
                 String offensiveMarker, List<String> uniqueMarkers, Map<String, String> legacySharedDefaults) {
        this.tier = tier;
        this.datapackKind = datapackKind;
        this.configFileName = configFileName;
        this.offensiveMarker = offensiveMarker;
        this.uniqueMarkers = uniqueMarkers;
        this.legacySharedDefaults = legacySharedDefaults;
    }

    public BuffTier tier() {
        return tier;
    }

    public String tierName() {
        return tier == BuffTier.STATIONARY ? "stationary" : "mobile";
    }

    public Path configFile() {
        return FMLPaths.CONFIGDIR.get().resolve("effective_instruments").resolve(configFileName);
    }

    private Path configDir() {
        return FMLPaths.CONFIGDIR.get().resolve("effective_instruments");
    }

    // --- Assembly ---

    /**
     * Build a candidate from every layer.
     *
     * @param lookup          preset facts against the registry candidate
     * @param includeConfig   honour the config-directory override file
     * @param worldLayer      operator edits for this tier, or {@code null}
     */
    public Candidate assemble(MappingAssembler.PresetLookup lookup, boolean includeConfig,
                              @Nullable JsonObject worldLayer, MappingAssembler.Report report) {
        long seed = com.crims.effectiveinstruments.data.WorldPatternSeed.currentSeed();
        com.crims.effectiveinstruments.melody.ActivationPolicy defPolicy = EIServerConfig.defaultActivationPolicySafe();
        int defLen = EIServerConfig.defaultGeneratedLengthSafe();
        Map<String, MappingAssembler.Entry> acc = new LinkedHashMap<>();
        for (AuraDataSources.Doc doc : AuraDataSources.documents(datapackKind)) {
            if (doc.json() == null) continue; // unreadable file, reported by the listener
            JsonObject root = AuraDataSources.object(doc);
            String source = "datapack " + doc.label();
            List<MappingAssembler.Row> rows = MappingAssembler.parse(root, source, report);
            MappingAssembler.apply(acc, rows, source, MappingAssembler.LegacyPolicy.NONE, lookup,
                    tierName(), seed, defPolicy, defLen, report);
        }
        if (includeConfig) {
            Path file = configFile();
            if (Files.exists(file)) {
                String source = "config " + configFileName;
                JsonObject root = readJson(file, source, report);
                if (root != null) {
                    List<MappingAssembler.Row> rows = MappingAssembler.parse(root, source, report);
                    // 1.7.0: rows that are exactly the shipped default (as earlier versions
                    // generated them) are not overrides: they defer to the datapack layer.
                    int before = rows.size();
                    rows = rows.stream().filter(r -> !isShippedDefaultRow(r)).toList();
                    if (rows.size() != before) {
                        report.notes.add(source + ": " + (before - rows.size())
                                + " row(s) equal the shipped default; the datapack mapping applies");
                    }
                    MappingAssembler.apply(acc, rows, source, legacyPolicy(root), lookup,
                            tierName(), seed, defPolicy, defLen, report);
                }
            }
        }
        if (worldLayer != null) {
            List<MappingAssembler.Row> rows = MappingAssembler.parse(worldLayer, WorldMappingOverrides.SOURCE_LABEL, report);
            MappingAssembler.apply(acc, rows, WorldMappingOverrides.SOURCE_LABEL, MappingAssembler.LegacyPolicy.NONE,
                    lookup, tierName(), seed, defPolicy, defLen, report);
        }
        Map<ResourceLocation, MappingAssembler.Entry> out = new LinkedHashMap<>();
        for (Map.Entry<String, MappingAssembler.Entry> e : acc.entrySet()) {
            out.put(new ResourceLocation(e.getKey()), e.getValue());
        }
        return new Candidate(tier, java.util.Collections.unmodifiableMap(out));
    }

    /** A row identical to what earlier versions generated for a shipped instrument. */
    private boolean isShippedDefaultRow(MappingAssembler.Row r) {
        if (r.patternConfig().hasOverrides()) return false;
        Map<String, ShippedMappings.Pair> shipped = tier == BuffTier.MOBILE ? ShippedMappings.mobile() : ShippedMappings.stationary();
        ShippedMappings.Pair p = shipped.get(r.instrument());
        if (p == null || !p.positive().equals(r.defaultId())) return false;
        return new java.util.HashSet<>(r.allowed()).equals(java.util.Set.of(p.positive(), p.offensive()));
    }

    /** Legacy interpretation for a config override file that predates the migrations. */
    MappingAssembler.LegacyPolicy legacyPolicy(JsonObject root) {
        int schema = 1;
        if (root.has(AuraSchema.FIELD) && root.get(AuraSchema.FIELD).isJsonPrimitive()) {
            try {
                schema = root.get(AuraSchema.FIELD).getAsInt();
            } catch (NumberFormatException ignored) {
                schema = 1;
            }
        }
        boolean offensivePending = !Files.exists(configDir().resolve(offensiveMarker))
                && schema < AuraSchema.MAPPING_VERSION;
        boolean uniquePending = !uniqueMarkers.isEmpty();
        for (String marker : uniqueMarkers) {
            if (Files.exists(configDir().resolve(marker))) {
                uniquePending = false;
                break;
            }
        }
        if (!offensivePending && !uniquePending) return MappingAssembler.LegacyPolicy.NONE;
        return new MappingAssembler.LegacyPolicy(offensivePending,
                uniquePending ? legacySharedDefaults : Map.of(),
                ShippedMappings::offensiveCounterpart,
                ShippedMappings::isShippedPositive);
    }

    @Nullable
    private static JsonObject readJson(Path file, String source, MappingAssembler.Report report) {
        try {
            String content = Files.readString(file, StandardCharsets.UTF_8);
            var el = JsonParser.parseString(content);
            if (!el.isJsonObject()) {
                report.problems.add(source + ": not a JSON object — file ignored");
                return null;
            }
            return el.getAsJsonObject();
        } catch (IOException | JsonParseException | IllegalStateException e) {
            report.problems.add(source + ": unreadable (" + e.getMessage() + ") — file ignored");
            return null;
        }
    }

    // --- Publish / query ---

    public void publish(Candidate candidate) {
        published = new Published(candidate.entries());
    }

    public void clear() {
        published = Published.EMPTY;
    }

    public Map<ResourceLocation, MappingAssembler.Entry> entries() {
        return published.entries();
    }

    @Nullable
    public MappingAssembler.Entry get(@Nullable ResourceLocation instrument) {
        return instrument == null ? null : published.entries().get(instrument);
    }

    @Nullable
    public SelectionRules.MappingView view(@Nullable ResourceLocation instrument) {
        MappingAssembler.Entry e = get(instrument);
        return e == null ? null : new SelectionRules.MappingView(e.defaultId(), e.allowed());
    }

    // --- Config override file maintenance (reset-mappings) ---

    /** Rows in the config override file that differ from what the lower layers would give. */
    public List<String> previewConfigReset(MappingAssembler.PresetLookup lookup) {
        List<String> lines = new ArrayList<>();
        Path file = configFile();
        if (!Files.exists(file)) {
            lines.add(configFileName + " does not exist — nothing to reset.");
            return lines;
        }
        MappingAssembler.Report scratch = new MappingAssembler.Report();
        Candidate without = assemble(lookup, false, null, scratch);
        Candidate with = assemble(lookup, true, null, scratch);
        for (Map.Entry<ResourceLocation, MappingAssembler.Entry> e : with.entries().entrySet()) {
            MappingAssembler.Entry base = without.entries().get(e.getKey());
            MappingAssembler.Entry now = e.getValue();
            if (!now.source().startsWith("config ")) continue;
            if (base == null) {
                lines.add(e.getKey() + ": override removed → instrument becomes unmapped");
            } else if (!base.defaultId().equals(now.defaultId())
                    || !base.allowed().equals(now.allowed())
                    || !base.patternConfig().equals(now.patternConfig())) {
                lines.add(e.getKey() + ": " + now.defaultId() + " " + now.allowed()
                        + " → " + base.defaultId() + " " + base.allowed());
            }
        }
        if (lines.isEmpty()) lines.add(configFileName + " matches the datapack mapping — resetting changes nothing in play.");
        return lines;
    }

    /** Move the override file to a timestamped backup. Returns the backup path, if any. */
    public Optional<Path> backupAndRemoveConfig() throws IOException {
        Path file = configFile();
        if (!Files.exists(file)) return Optional.empty();
        String stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS"));
        Path backup = file.resolveSibling(configFileName + ".bak-" + stamp);
        Files.move(file, backup, StandardCopyOption.REPLACE_EXISTING);
        EffectiveInstrumentsMod.LOGGER.info("Backed up {} to {}", file, backup);
        return Optional.of(backup);
    }

    /** Restore the newest backup over the override file (the current file is backed up first). */
    public Optional<Path> restoreLatestBackup() throws IOException {
        Path dir = configDir();
        if (!Files.isDirectory(dir)) return Optional.empty();
        Optional<Path> latest;
        try (Stream<Path> files = Files.list(dir)) {
            latest = files.filter(p -> p.getFileName().toString().startsWith(configFileName + ".bak-"))
                    .max(Comparator.comparing(p -> p.getFileName().toString()));
        }
        if (latest.isEmpty()) return Optional.empty();
        Path file = configFile();
        if (Files.exists(file)) backupAndRemoveConfig();
        String content = Files.readString(latest.get(), StandardCharsets.UTF_8);
        ConfigIO.writeAtomically(file, content);
        Files.delete(latest.get());
        return latest;
    }

    /** Whether config overrides are currently honoured. */
    public static boolean configOverridesEnabled() {
        return EIServerConfig.allowConfigOverridesSafe();
    }
}
