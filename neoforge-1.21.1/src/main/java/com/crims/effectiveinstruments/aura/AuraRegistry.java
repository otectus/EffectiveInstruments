package com.crims.effectiveinstruments.aura;

import com.crims.effectiveinstruments.EffectiveInstrumentsMod;
import com.crims.effectiveinstruments.config.EIServerConfig;
import com.crims.effectiveinstruments.config.InstrumentDurabilityConfig;
import com.crims.effectiveinstruments.spell.CatalogResolver;
import com.crims.effectiveinstruments.spell.DefaultSpellCatalog;
import com.crims.effectiveinstruments.spell.ProviderStatus;
import com.crims.effectiveinstruments.spell.ResolvedAuraCatalog;
import com.crims.effectiveinstruments.spell.SpellCheck;
import com.crims.effectiveinstruments.spell.SpellInfo;
import com.crims.effectiveinstruments.spell.SpellProvider;
import com.crims.effectiveinstruments.spell.SpellProviderMode;
import com.crims.effectiveinstruments.spell.SpellProviders;
import com.crims.effectiveinstruments.spell.SpellResourceMode;
import com.google.gson.JsonObject;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.core.registries.BuiltInRegistries;

import javax.annotation.Nullable;
import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * Owner of the loaded aura presets and of the server's resolved spell catalog.
 *
 * <p>1.7.0: the snapshot is rebuilt by {@link #rebuild} from datapacks, the
 * optional config-directory overrides and the world's operator mapping edits.
 *
 * <p>1.7.0 model:
 * <ul>
 *   <li>All state lives in one immutable {@link Snapshot} published with a single
 *       volatile write, so readers (tick loop, packet handlers, the integrated
 *       client) never see a half-applied reload.</li>
 *   <li>{@code source} holds presets exactly as parsed from disk; {@code effective}
 *       holds what the server executes after the in-memory replacement layer
 *       ({@link CatalogResolver}) swapped eligible shipped defaults to their
 *       catalog spell. {@link #getById} returns the effective preset.</li>
 *   <li>A reload parses into a candidate, validates it, builds candidate mappings
 *       (while {@link #getById} resolves against the candidate on the loading
 *       thread only), resolves the catalog, and only then publishes. Malformed
 *       edited data keeps the last valid snapshot and reports the offending path.</li>
 * </ul>
 */
public final class AuraRegistry {

    /** Why the published snapshot changed. */
    public enum ChangeReason { BOOT, CONFIG_RESOLVED, RELOAD, PROVIDER_REFRESH }

    /** Notification sent after every publish (server thread). */
    public record Change(long oldRevision, long newRevision, ChangeReason reason) {}

    /**
     * Result of {@link #reload()}.
     *
     * @param success   false when the previous snapshot was kept
     * @param problems  offending paths and reasons (malformed files, unusable mappings)
     * @param skipped   benign skips reported for information
     */
    public record ReloadResult(boolean success, List<String> problems, List<String> skipped) {}

    private record Snapshot(
            long revision,
            Map<String, AuraPreset> source,
            Map<String, AuraPreset> effective,
            List<AuraPreset> enabled,
            ResolvedAuraCatalog catalog,
            Map<ResourceLocation, com.crims.effectiveinstruments.melody.ResolvedInstrumentPatterns> stationaryPatterns,
            Map<ResourceLocation, com.crims.effectiveinstruments.melody.ResolvedInstrumentPatterns> mobilePatterns,
            boolean loaded
    ) {}

    static final Snapshot EMPTY = new Snapshot(0L, Map.of(), Map.of(), List.of(),
            ResolvedAuraCatalog.empty(), Map.of(), Map.of(), false);

    private static volatile Snapshot current = EMPTY;
    /** Candidate visible only to the thread performing a reload. */
    private static final ThreadLocal<Map<String, AuraPreset>> CANDIDATE = new ThreadLocal<>();
    private static long revisionCounter = 0L;
    private static final List<Consumer<Change>> LISTENERS = new CopyOnWriteArrayList<>();

    /** Register a publish listener (scheduler invalidation, client catalog sync). */
    public static void addListener(Consumer<Change> listener) {
        LISTENERS.add(listener);
    }

    /** Kept for API compatibility: a full rebuild (see {@link #rebuild}). */
    public static void load() {
        rebuild(ChangeReason.RELOAD);
    }

    /**
     * Kept for API compatibility. 1.7.0: the config-dependent tail no longer exists
     * on its own — the whole registry is rebuilt once the SERVER config is loaded.
     */
    public static void refreshConfigDerived() {
        rebuild(ChangeReason.CONFIG_RESOLVED);
    }

    /** Kept for API compatibility: {@code /effectiveinstruments reload}. */
    public static ReloadResult reload() {
        return rebuild(ChangeReason.RELOAD);
    }

    /**
     * 1.7.0: build one validated snapshot from every data layer and publish it
     * atomically (handoff §1, §6):
     * <ol>
     *   <li>presets — datapacks ({@code data/<ns>/effectiveinstruments/aura/presets/}),
     *       then the optional config-directory overrides;</li>
     *   <li>stationary and mobile mappings — datapacks, config override file, world
     *       operator edits ({@link MappingAssembler});</li>
     *   <li>durability — datapacks, config override file;</li>
     *   <li>entity classification overrides and the derived caches;</li>
     *   <li>spell catalog resolution.</li>
     * </ol>
     * A bad row (preset file, mapping row, durability row) is reported with its
     * source, key and reason and the rest still loads. A preset file that was valid
     * in the previous snapshot and is now malformed keeps its previous version. When
     * the candidate cannot be built at all, or would leave no presets where the
     * previous snapshot had some, nothing is published and the last working snapshot
     * stays. Mappings and durability are published before the snapshot's listeners
     * run, so the client resync sees the new mappings.
     */
    public static synchronized ReloadResult rebuild(ChangeReason reason) {
        Snapshot prev = current;
        List<String> problems = new ArrayList<>();
        List<String> notes = new ArrayList<>();
        List<String> skipped = new ArrayList<>();
        boolean includeConfig = EIServerConfig.allowConfigOverridesSafe();
        boolean includeWorld = EIServerConfig.safe(EIServerConfig.ALLOW_OPERATOR_MAPPING_EDITS, Boolean.TRUE);

        Map<String, AuraPreset> source;
        Map<String, String> sources;
        MappingTable.Candidate stationary;
        MappingTable.Candidate mobile;
        InstrumentDurabilityConfig.Candidate durability;
        try {
            for (String err : com.crims.effectiveinstruments.data.AuraDataReloadListener.lastErrors()) {
                problems.add("datapack " + err);
            }
            PresetLayers layers = assemblePresets(prev, includeConfig, problems, notes, skipped);
            source = layers.presets();
            sources = layers.sources();
            if (source.isEmpty() && prev.loaded() && !prev.source().isEmpty()) {
                problems.add("no aura presets could be loaded — keeping the previous data");
                logRejected(prev, problems);
                return new ReloadResult(false, problems, skipped);
            }

            MappingAssembler.Report mapReport = new MappingAssembler.Report();
            CANDIDATE.set(source);
            try {
                MappingAssembler.PresetLookup stationaryLookup = id -> supportsTier(source, id, BuffTier.STATIONARY);
                MappingAssembler.PresetLookup mobileLookup = id -> supportsTier(source, id, BuffTier.MOBILE);
                stationary = InstrumentAuraMapping.table().assemble(stationaryLookup, includeConfig,
                        includeWorld ? com.crims.effectiveinstruments.data.WorldMappingOverrides.layer(BuffTier.STATIONARY) : null,
                        mapReport);
                mobile = MobileInstrumentAuraMapping.table().assemble(mobileLookup, includeConfig,
                        includeWorld ? com.crims.effectiveinstruments.data.WorldMappingOverrides.layer(BuffTier.MOBILE) : null,
                        mapReport);
            } finally {
                CANDIDATE.remove();
            }
            problems.addAll(mapReport.problems);
            notes.addAll(mapReport.notes);
            durability = InstrumentDurabilityConfig.assemble(includeConfig, problems, notes);
        } catch (RuntimeException e) {
            EffectiveInstrumentsMod.LOGGER.error("Aura data rebuild failed — keeping revision {}", prev.revision(), e);
            problems.add("rebuild failed: " + e);
            return new ReloadResult(false, problems, skipped);
        }

        // Commit. Mappings and durability first so publish listeners (client resync,
        // session reconciliation) observe a consistent registry.
        InstrumentAuraMapping.table().publish(stationary);
        MobileInstrumentAuraMapping.table().publish(mobile);
        InstrumentDurabilityConfig.publish(durability);
        Set<ResourceLocation> instruments = new LinkedHashSet<>(stationary.entries().keySet());
        instruments.addAll(mobile.entries().keySet());
        com.crims.effectiveinstruments.durability.InstrumentDurability.publishMappedInstruments(instruments);
        AuraApplicator.invalidatePetAllowlistCache();
        com.crims.effectiveinstruments.durability.InstrumentDurability.invalidateEntryCache();
        com.crims.effectiveinstruments.data.EntityClassificationLoader.load();
        lastReport = new DataReport(List.copyOf(problems), List.copyOf(notes), List.copyOf(skipped),
                includeConfig, includeWorld);
        presetSources = Map.copyOf(sources);

        Resolved r = resolve(source);
        publish(source, r.effective(), r.catalog(), reason);

        for (String line : problems) EffectiveInstrumentsMod.LOGGER.warn("Aura data: {}", line);
        for (String line : notes) EffectiveInstrumentsMod.LOGGER.info("Aura data: {}", line);
        EffectiveInstrumentsMod.LOGGER.info(
                "Aura data {} (revision {}): {} presets ({} enabled), {} stationary / {} mobile mappings, "
                        + "{} durability rows, config overrides {}, operator edits {}, {} problem(s)",
                reason, current.revision(), source.size(), current.enabled().size(),
                stationary.entries().size(), mobile.entries().size(), durability.entries().size(),
                includeConfig ? "on" : "off", includeWorld ? "on" : "off", problems.size());
        auditUniqueness(source.values());
        return new ReloadResult(true, problems, skipped);
    }

    private static void logRejected(Snapshot prev, List<String> problems) {
        EffectiveInstrumentsMod.LOGGER.error("Aura data rebuild rejected — kept revision {}. Problems: {}",
                prev.revision(), problems);
    }

    @Nullable
    private static Boolean supportsTier(Map<String, AuraPreset> presets, String id, BuffTier tier) {
        AuraPreset p = presets.get(id);
        return p == null ? null : p.supports(tier);
    }

    /** Presets after layering, with the winning source of each id. */
    private record PresetLayers(Map<String, AuraPreset> presets, Map<String, String> sources) {}

    private static PresetLayers assemblePresets(Snapshot prev, boolean includeConfig, List<String> problems,
                                                List<String> notes, List<String> skipped) {
        Map<String, AuraPreset> acc = new LinkedHashMap<>();
        Map<String, String> src = new LinkedHashMap<>();
        Map<String, String> prevSources = presetSources;
        for (com.crims.effectiveinstruments.data.AuraDataSources.Doc doc
                : com.crims.effectiveinstruments.data.AuraDataSources.documents(
                        com.crims.effectiveinstruments.data.AuraDataSources.Kind.PRESETS)) {
            String id = com.crims.effectiveinstruments.data.AuraDataSources.presetId(doc);
            String label = "datapack " + doc.label();
            if (!AuraJsonLoader.isValidPresetId(id)) {
                problems.add(label + ": preset id '" + id + "' must be [a-z0-9_]+ (at most 64 characters) — skipped");
                continue;
            }
            JsonObject obj = com.crims.effectiveinstruments.data.AuraDataSources.object(doc);
            if (obj == null) {
                if (doc.json() != null) problems.add(label + ": not a JSON object");
                keepPrevious(id, label, prev, prevSources, acc, src, notes);
                continue;
            }
            AuraJsonLoader.ParseOutcome outcome;
            try {
                outcome = AuraJsonLoader.parseObject(id, label, obj);
            } catch (RuntimeException e) {
                outcome = new AuraJsonLoader.ParseOutcome.Malformed(label, e.toString());
            }
            if (outcome instanceof AuraJsonLoader.ParseOutcome.Ok ok) {
                String before = src.get(id);
                if (before != null) notes.add("preset '" + id + "': " + label + " overrides " + before);
                acc.put(id, ok.preset());
                src.put(id, label);
            } else if (outcome instanceof AuraJsonLoader.ParseOutcome.Skipped sk) {
                skipped.add(sk.file() + ": " + sk.reason());
            } else if (outcome instanceof AuraJsonLoader.ParseOutcome.Malformed m) {
                problems.add(m.file() + ": " + m.reason());
                keepPrevious(id, label, prev, prevSources, acc, src, notes);
            }
        }
        if (includeConfig) {
            AuraJsonLoader.ensureReadme();
            AuraJsonLoader.LoadReport report = AuraJsonLoader.scan();
            int untouched = 0;
            for (AuraPreset p : report.presets()) {
                String label = "config auras/" + p.id() + ".json";
                String before = src.get(p.id());
                // 1.7.0: files earlier versions generated into the config directory and
                // nobody edited are not overrides — they must not mask a datapack that
                // changes the same preset.
                if (before != null && before.startsWith("datapack ")
                        && shippedState(p) == CatalogResolver.ShippedState.UNTOUCHED) {
                    untouched++;
                    continue;
                }
                if (before != null) notes.add("preset '" + p.id() + "': " + label + " overrides " + before);
                acc.put(p.id(), p);
                src.put(p.id(), label);
            }
            if (untouched > 0) {
                notes.add(untouched + " config preset file(s) are untouched generated defaults; the datapack versions apply");
            }
            skipped.addAll(report.skipped());
            for (String bad : report.malformed()) {
                problems.add("config auras/" + bad);
                int colon = bad.indexOf(".json");
                if (colon > 0) {
                    String id = bad.substring(0, colon);
                    keepPrevious(id, "config auras/" + id + ".json", prev, prevSources, acc, src, notes);
                }
            }
        }
        // Stable registry order: sortOrder, then id.
        List<AuraPreset> ordered = new ArrayList<>(acc.values());
        ordered.sort(Comparator.<AuraPreset>comparingInt(AuraPreset::sortOrder).thenComparing(AuraPreset::id));
        Map<String, AuraPreset> out = new LinkedHashMap<>();
        for (AuraPreset p : ordered) out.put(p.id(), p);
        return new PresetLayers(out, src);
    }

    /** A malformed file that was valid last time keeps its previous version (reported). */
    private static void keepPrevious(String id, String label, Snapshot prev, Map<String, String> prevSources,
                                     Map<String, AuraPreset> acc, Map<String, String> src, List<String> notes) {
        AuraPreset previous = prev.source().get(id);
        if (previous != null && label.equals(prevSources.get(id))) {
            acc.put(id, previous);
            src.put(id, label);
            notes.add("preset '" + id + "': keeping the previous valid version of " + label);
        }
    }

    /** Problems and notes of the last committed rebuild (diagnostics). */
    public record DataReport(List<String> problems, List<String> notes, List<String> skipped,
                             boolean configOverrides, boolean operatorEdits) {
        static final DataReport EMPTY = new DataReport(List.of(), List.of(), List.of(), true, true);
    }

    private static volatile DataReport lastReport = DataReport.EMPTY;
    private static volatile Map<String, String> presetSources = Map.of();

    public static DataReport lastReport() {
        return lastReport;
    }

    /** Winning source of a preset id ("datapack …" or "config …"), or {@code null}. */
    @Nullable
    public static String sourceOfPreset(String id) {
        return presetSources.get(id);
    }

    /** Drop all server data (server stopped) so the next world starts clean. */
    public static synchronized void clearForServerStop() {
        InstrumentAuraMapping.table().clear();
        MobileInstrumentAuraMapping.table().clear();
        InstrumentDurabilityConfig.clear();
        presetSources = Map.of();
        lastReport = DataReport.EMPTY;
        // Revision stays monotonic across worlds in one JVM (clients compare it).
        current = new Snapshot(current.revision(), Map.of(), Map.of(), List.of(),
                ResolvedAuraCatalog.empty(), Map.of(), Map.of(), false);
    }

    // --- Selection helpers (shared by packets, tick loops and the catalog sync) ---

    /** Every published preset as a {@link SelectionRules.PresetView}, by id and in registry order. */
    public static Map<String, SelectionRules.PresetView> presetViews() {
        if (CANDIDATE.get() == null) {
            ViewCache cache = viewCache;
            Snapshot snap = current;
            if (cache != null && cache.snapshot() == snap) return cache.views();
            Map<String, SelectionRules.PresetView> views = buildViews(snap.effective().values());
            viewCache = new ViewCache(snap, views);
            return views;
        }
        return buildViews(getAllPresets());
    }

    private record ViewCache(Snapshot snapshot, Map<String, SelectionRules.PresetView> views) {}

    private static volatile ViewCache viewCache;

    private static Map<String, SelectionRules.PresetView> buildViews(Collection<AuraPreset> presets) {
        Map<String, SelectionRules.PresetView> out = new LinkedHashMap<>();
        for (AuraPreset p : presets) out.put(p.id(), SelectionRules.PresetView.of(p));
        return Collections.unmodifiableMap(out);
    }

    /** Choosable presets for a tier and (possibly absent) mapping. */
    public static List<AuraPreset> allowedPresets(BuffTier tier, @Nullable SelectionRules.MappingView mapping) {
        Map<String, SelectionRules.PresetView> views = presetViews();
        List<AuraPreset> out = new ArrayList<>();
        for (String id : SelectionRules.allowedIds(tier, mapping, views, views.values())) {
            getById(id).ifPresent(out::add);
        }
        return out;
    }

    /** The stored choice of a performer for one instrument, resolved against the published data. */
    public static SelectionRules.Outcome resolveSelection(@Nullable net.minecraft.server.MinecraftServer server,
                                                          java.util.UUID performer, BuffTier tier,
                                                          @Nullable ResourceLocation instrument) {
        AuraSelections.Choice choice = server == null ? AuraSelections.Choice.DEFAULT
                : AuraSelections.get(server).get(performer, tier, instrument);
        return resolveChoice(tier, instrument, choice);
    }

    /** Resolve an explicit choice (not necessarily stored) against the published data. */
    public static SelectionRules.Outcome resolveChoice(BuffTier tier, @Nullable ResourceLocation instrument,
                                                       AuraSelections.Choice choice) {
        MappingTable table = tier == BuffTier.MOBILE ? MobileInstrumentAuraMapping.table() : InstrumentAuraMapping.table();
        Map<String, SelectionRules.PresetView> views = presetViews();
        return SelectionRules.resolve(tier, choice.mode(), choice.auraId(), table.view(instrument), views, views.values());
    }

    /**
     * Re-run provider selection over the current source presets — e.g. after the
     * provider finished initialising or a datapack reload changed the native spell
     * configuration. Publishes a new revision. No-op before the first rebuild.
     */
    public static synchronized void resolveCatalog(ChangeReason reason) {
        Snapshot snap = current;
        if (!snap.loaded()) return;
        Resolved r = resolve(snap.source());
        publish(snap.source(), r.effective(), r.catalog(), reason);
    }

    public static boolean isLoaded() {
        return current.loaded();
    }

    /** Monotonic revision of the published snapshot. */
    public static long revision() {
        return current.revision();
    }

    /** Effective presets (after spell replacement), registry order. */
    public static Collection<AuraPreset> getAllPresets() {
        Map<String, AuraPreset> candidate = CANDIDATE.get();
        return Collections.unmodifiableCollection((candidate != null ? candidate : current.effective()).values());
    }

    /** Effective preset by id. During a reload, the loading thread sees the candidate. */
    public static Optional<AuraPreset> getById(String id) {
        Map<String, AuraPreset> candidate = CANDIDATE.get();
        if (candidate != null) return Optional.ofNullable(candidate.get(id));
        return Optional.ofNullable(current.effective().get(id));
    }

    /** Preset exactly as loaded from disk (legacy effects for replaced shipped defaults). */
    public static Optional<AuraPreset> getSourceById(String id) {
        return Optional.ofNullable(current.source().get(id));
    }

    public static List<AuraPreset> getEnabledPresets() {
        Map<String, AuraPreset> candidate = CANDIDATE.get();
        if (candidate != null) {
            return candidate.values().stream().filter(AuraPreset::enabled).toList();
        }
        return current.enabled();
    }

    /** The resolved catalog of the published snapshot. */
    public static ResolvedAuraCatalog catalog() {
        return current.catalog();
    }

    /** Resolved entry for one preset id, if the catalog was resolved. */
    public static Optional<ResolvedAuraCatalog.Entry> resolved(String id) {
        return current.catalog().get(id);
    }

    /**
     * 1.8.0: resolved melodic invocation policy and runnable pattern table for an
     * instrument on {@code tier}.
     */
    public static com.crims.effectiveinstruments.melody.ResolvedInstrumentPatterns resolvedPatterns(
            BuffTier tier, @Nullable ResourceLocation instrument) {
        if (instrument == null) {
            return com.crims.effectiveinstruments.melody.ResolvedInstrumentPatterns.legacy(
                    "", com.crims.effectiveinstruments.melody.NoteDomain.forInstrument(null, tier));
        }
        Snapshot snap = current;
        Map<ResourceLocation, com.crims.effectiveinstruments.melody.ResolvedInstrumentPatterns> map =
                tier == BuffTier.MOBILE ? snap.mobilePatterns() : snap.stationaryPatterns();
        com.crims.effectiveinstruments.melody.ResolvedInstrumentPatterns found = map.get(instrument);
        if (found != null) return found;

        // Unmapped third-party/tagged instrument: inherit server default policy.
        String instKey = instrument.toString();
        com.crims.effectiveinstruments.melody.NoteDomain dom =
                com.crims.effectiveinstruments.melody.NoteDomain.forInstrument(instKey, tier);
        com.crims.effectiveinstruments.melody.ActivationPolicy defPolicy = EIServerConfig.defaultActivationPolicySafe();
        if (!defPolicy.requiresPattern()) {
            return com.crims.effectiveinstruments.melody.ResolvedInstrumentPatterns.legacy(instKey, dom);
        }
        return new com.crims.effectiveinstruments.melody.ResolvedInstrumentPatterns(
                instKey,
                defPolicy,
                EIServerConfig.unverifiedBackendPolicySafe(),
                EIServerConfig.defaultHintVisibilitySafe(),
                com.crims.effectiveinstruments.melody.PatternLatchScope.SESSION,
                dom,
                Map.of(),
                Map.of(),
                true
        );
    }

    /**
     * 1.8.0: active runnable pattern map for an instrument session, synthesizing a
     * single deterministic target pattern for an unmapped tagged instrument when
     * {@code SELECTED_PATTERN} is active globally.
     */
    public static Map<String, List<String>> runnablePatternsForSession(
            BuffTier tier, @Nullable ResourceLocation instrument, @Nullable String selectedAuraId) {
        if (instrument == null) return Map.of();
        com.crims.effectiveinstruments.melody.ResolvedInstrumentPatterns resolved = resolvedPatterns(tier, instrument);
        if (!resolved.requiresPattern()) return Map.of();
        MappingTable table = tier == BuffTier.MOBILE ? MobileInstrumentAuraMapping.table() : InstrumentAuraMapping.table();
        if (table.get(instrument) != null) {
            return filterOffensiveEnabled(resolved.runnablePatterns());
        }
        // Unmapped instrument under global SELECTED_PATTERN: derive single aura sequence on demand.
        if (resolved.policy() == com.crims.effectiveinstruments.melody.ActivationPolicy.SELECTED_PATTERN
                && selectedAuraId != null) {
            Map<String, SelectionRules.PresetView> views = presetViews();
            if (!SelectionRules.accepts(tier, selectedAuraId, null, views, views.values())) return Map.of();
            Optional<ResolvedAuraCatalog.Entry> catEntry = current.catalog().get(selectedAuraId);
            if (catEntry.isPresent() && !catEntry.get().runnable()) return Map.of();
            AuraPreset preset = getById(selectedAuraId).orElse(null);
            if (preset == null || !preset.enabled() || (preset.isOffensive() && !EIServerConfig.safe(EIServerConfig.OFFENSIVE_AURAS_ENABLED, true))) {
                return Map.of();
            }
            long seed = com.crims.effectiveinstruments.data.WorldPatternSeed.currentSeed();
            com.crims.effectiveinstruments.data.WorldPatternSeed.ensurePersisted("unmapped_selected_pattern");
            List<String> seq = com.crims.effectiveinstruments.melody.PatternGenerator.generateSingle(
                    seed, table.tierName(), instrument.toString(), selectedAuraId,
                    resolved.domain(), EIServerConfig.defaultGeneratedLengthSafe());
            return Map.of(selectedAuraId, seq);
        }
        return Map.of();
    }

    private static Map<String, List<String>> filterOffensiveEnabled(Map<String, List<String>> runnable) {
        if (runnable.isEmpty() || EIServerConfig.safe(EIServerConfig.OFFENSIVE_AURAS_ENABLED, true)) {
            return runnable;
        }
        Map<String, List<String>> filtered = new LinkedHashMap<>();
        for (Map.Entry<String, List<String>> e : runnable.entrySet()) {
            AuraPreset p = getById(e.getKey()).orElse(null);
            if (p != null && !p.isOffensive()) filtered.put(e.getKey(), e.getValue());
        }
        return Collections.unmodifiableMap(filtered);
    }

    // --- Resolution ---

    private record Resolved(Map<String, AuraPreset> effective, ResolvedAuraCatalog catalog) {}

    private static Resolved resolve(Map<String, AuraPreset> source) {
        SpellProviderMode mode = configOr(() -> EIServerConfig.IRONS_PROVIDER_MODE.get(), SpellProviderMode.AUTO);
        boolean replace = configOr(() -> EIServerConfig.IRONS_REPLACE_BUILT_IN_DEFAULTS.get(), Boolean.TRUE);
        SpellResourceMode resourceMode = configOr(() -> EIServerConfig.IRONS_RESOURCE_MODE.get(), SpellResourceMode.INSTRUMENT);
        Optional<SpellProvider> provider = SpellProviders.registered();
        ProviderStatus status = SpellProviders.status();
        CatalogResolver.ProviderView view = provider.isEmpty() ? CatalogResolver.ProviderView.ABSENT
                : new CatalogResolver.ProviderView() {
                    @Override
                    public boolean available() {
                        return status.available();
                    }

                    @Override
                    public SpellCheck check(String spellId, int level) {
                        return provider.get().check(ResourceLocation.parse(spellId), level);
                    }
                };

        Map<String, AuraPreset> effective = new LinkedHashMap<>();
        Map<String, ResolvedAuraCatalog.Entry> entries = new LinkedHashMap<>();
        int replaced = 0;
        for (AuraPreset src : source.values()) {
            AuraAction.SpellCast declared = src.spellAction();
            CatalogResolver.Facts facts = new CatalogResolver.Facts(
                    src.id(), src.polarity(), shippedState(src), src.meta().providerOverride(),
                    declared == null ? null : declared.spellId().toString(),
                    declared == null ? 0 : declared.spellLevel(),
                    declared == null ? null : declared.placement().name());
            CatalogResolver.Resolution res = CatalogResolver.resolve(facts, mode, replace, view);
            AuraPreset eff = src;
            if (res.kind() == CatalogResolver.Kind.CATALOG_SPELL) {
                eff = substituteCatalogSpell(src);
                replaced++;
            }
            SpellInfo info = null;
            if (res.isSpell() && res.availability().available() && provider.isPresent() && res.spellId() != null) {
                info = provider.get().describe(ResourceLocation.parse(res.spellId()), res.level(), null).orElse(null);
            }
            effective.put(src.id(), eff);
            entries.put(src.id(), new ResolvedAuraCatalog.Entry(eff, src, res, info));
        }
        ResolvedAuraCatalog catalog = new ResolvedAuraCatalog(revisionCounter + 1, mode, resourceMode, status, entries);
        EffectiveInstrumentsMod.LOGGER.info(
                "Aura catalog resolved: providerMode={} provider={} ({}), {} of {} presets perform spells "
                        + "({} shipped defaults replaced in memory)",
                mode, status.available() ? "available" : "unavailable", status.detail(),
                catalog.spellEntryCount(), source.size(), replaced);
        return new Resolved(effective, catalog);
    }

    /** Effective preset for an untouched (or opted-in) shipped default. */
    private static AuraPreset substituteCatalogSpell(AuraPreset src) {
        DefaultSpellCatalog.CatalogSpell spell = DefaultSpellCatalog.spellFor(src.id()).orElseThrow();
        AuraAction.SpellCast action = new AuraAction.SpellCast(
                AuraAction.SpellCast.PROVIDER_IRONS,
                ResourceLocation.parse(spell.spellId()),
                DefaultSpellCatalog.DEFAULT_SPELL_LEVEL,
                spell.groundPlaced() ? AuraAction.Placement.PERFORMER_GROUND : AuraAction.Placement.PERFORMER,
                0);
        // Musical name kept; the description must describe the actual result unless
        // the author wrote their own. Default icons point at the native spell icon
        // (referenced at runtime, never copied); custom icons are kept.
        Component desc = src.meta().descriptionIsDefault()
                ? Component.translatable(spell.descriptionKey())
                : src.description();
        ResourceLocation nativeIcon = ResourceLocation.fromNamespaceAndPath("irons_spellbooks",
                "textures/gui/spell_icons/" + spell.spellPath() + ".png");
        ResourceLocation icon = src.meta().iconIsDefault() ? nativeIcon : src.iconTexture();
        ResourceLocation iconSelected = src.meta().iconIsDefault() ? nativeIcon : src.selectedIconTexture();
        return src.withAction(action, desc, icon, iconSelected);
    }

    /** Untouched-default test for the replacement layer. */
    public static CatalogResolver.ShippedState shippedState(AuraPreset p) {
        if (!ShippedAuraDefaults.isShippedId(p.id())) return CatalogResolver.ShippedState.NOT_SHIPPED;
        String fp = p.meta().gameplayFingerprint();
        if (ShippedAuraDefaults.isRecognizedDefault(p.id(), fp)) return CatalogResolver.ShippedState.UNTOUCHED;
        String declared = p.meta().declaredFingerprintDigest();
        if (declared != null && !fp.isEmpty() && declared.equals(GameplayFingerprint.digest(fp))) {
            return CatalogResolver.ShippedState.UNTOUCHED;
        }
        return CatalogResolver.ShippedState.CUSTOMIZED;
    }

    // --- Publish ---

    private static void publish(Map<String, AuraPreset> source, Map<String, AuraPreset> effective,
                                ResolvedAuraCatalog catalog, ChangeReason reason) {
        long old = current.revision();
        long rev = ++revisionCounter;
        ResolvedAuraCatalog stamped = new ResolvedAuraCatalog(rev, catalog.mode(), catalog.resourceMode(),
                catalog.providerStatus(), catalog.entries());
        List<AuraPreset> enabled = effective.values().stream().filter(AuraPreset::enabled).toList();
        Map<String, SelectionRules.PresetView> views = buildViews(effective.values());
        boolean[] anyGenerated = {false};
        Map<ResourceLocation, com.crims.effectiveinstruments.melody.ResolvedInstrumentPatterns> statPatterns =
                buildTierPatterns(BuffTier.STATIONARY, InstrumentAuraMapping.table(), views, stamped, anyGenerated);
        Map<ResourceLocation, com.crims.effectiveinstruments.melody.ResolvedInstrumentPatterns> mobPatterns =
                buildTierPatterns(BuffTier.MOBILE, MobileInstrumentAuraMapping.table(), views, stamped, anyGenerated);
        if (anyGenerated[0]) {
            com.crims.effectiveinstruments.data.WorldPatternSeed.ensurePersisted("registry_publish");
        }
        current = new Snapshot(rev, Collections.unmodifiableMap(new LinkedHashMap<>(source)),
                Collections.unmodifiableMap(new LinkedHashMap<>(effective)),
                enabled, stamped, statPatterns, mobPatterns, true);
        Change change = new Change(old, rev, reason);
        for (Consumer<Change> l : LISTENERS) {
            try {
                l.accept(change);
            } catch (Throwable t) {
                EffectiveInstrumentsMod.LOGGER.error("Aura registry listener failed for {}", change, t);
            }
        }
    }

    private static Map<ResourceLocation, com.crims.effectiveinstruments.melody.ResolvedInstrumentPatterns> buildTierPatterns(
            BuffTier tier,
            MappingTable table,
            Map<String, SelectionRules.PresetView> views,
            ResolvedAuraCatalog catalog,
            boolean[] anyGenerated
    ) {
        long seed = com.crims.effectiveinstruments.data.WorldPatternSeed.currentSeed();
        com.crims.effectiveinstruments.melody.ActivationPolicy defPolicy = EIServerConfig.defaultActivationPolicySafe();
        com.crims.effectiveinstruments.melody.UnverifiedBackendPolicy defFallback = EIServerConfig.unverifiedBackendPolicySafe();
        com.crims.effectiveinstruments.melody.HintVisibility defHints = EIServerConfig.defaultHintVisibilitySafe();
        int defLen = EIServerConfig.defaultGeneratedLengthSafe();

        Map<ResourceLocation, com.crims.effectiveinstruments.melody.ResolvedInstrumentPatterns> out = new LinkedHashMap<>();
        for (Map.Entry<ResourceLocation, MappingAssembler.Entry> me : table.entries().entrySet()) {
            ResourceLocation instId = me.getKey();
            String instKey = instId.toString();
            MappingAssembler.Entry entry = me.getValue();
            com.crims.effectiveinstruments.melody.InstrumentPatternConfig pcfg = entry.patternConfig();
            com.crims.effectiveinstruments.melody.ActivationPolicy policy = pcfg.effectivePolicy(defPolicy);
            com.crims.effectiveinstruments.melody.UnverifiedBackendPolicy fallback = pcfg.effectiveUnverifiedFallback(defFallback);
            com.crims.effectiveinstruments.melody.HintVisibility hints = pcfg.effectiveHintVisibility(defHints);
            com.crims.effectiveinstruments.melody.PatternLatchScope latch = pcfg.effectiveLatchScope();
            com.crims.effectiveinstruments.melody.NoteDomain domain = pcfg.declaredDomain() != null
                    ? pcfg.declaredDomain()
                    : com.crims.effectiveinstruments.melody.NoteDomain.forInstrument(instKey, tier);

            if (!policy.requiresPattern() && !pcfg.hasOverrides()) {
                out.put(instId, new com.crims.effectiveinstruments.melody.ResolvedInstrumentPatterns(
                        instKey, policy, fallback, hints, latch, domain, Map.of(), Map.of(), false));
                continue;
            }

            com.crims.effectiveinstruments.melody.PatternGenerator.GenerationResult gen =
                    com.crims.effectiveinstruments.melody.PatternGenerator.resolve(
                            seed, table.tierName(), instKey, domain, entry.allowed(), pcfg, policy, defLen);
            Map<String, List<String>> allPatterns = Map.of();
            boolean usedGen = false;
            if (gen instanceof com.crims.effectiveinstruments.melody.PatternGenerator.GenerationResult.Ok ok) {
                allPatterns = ok.patterns();
                usedGen = ok.usesGenerated();
                if (usedGen && policy.requiresPattern()) anyGenerated[0] = true;
            } else if (gen instanceof com.crims.effectiveinstruments.melody.PatternGenerator.GenerationResult.Failure fail) {
                EffectiveInstrumentsMod.LOGGER.warn("Pattern resolution skipped for {}: {}", instKey, fail.reason());
            }

            List<String> choosable = SelectionRules.allowedIds(
                    tier, new SelectionRules.MappingView(entry.defaultId(), entry.allowed()), views, views.values());
            Map<String, List<String>> runnable = new LinkedHashMap<>();
            for (String auraId : choosable) {
                List<String> seq = allPatterns.get(auraId);
                if (seq == null) continue;
                ResolvedAuraCatalog.Entry catEntry = catalog.entries().get(auraId);
                if (catEntry != null && !catEntry.runnable()) continue;
                runnable.put(auraId, seq);
            }
            out.put(instId, new com.crims.effectiveinstruments.melody.ResolvedInstrumentPatterns(
                    instKey, policy, fallback, hints, latch, domain, allPatterns, runnable, usedGen));
        }
        return Collections.unmodifiableMap(out);
    }

    private static Map<String, AuraPreset> index(List<AuraPreset> presets) {
        Map<String, AuraPreset> map = new LinkedHashMap<>();
        for (AuraPreset p : presets) map.put(p.id(), p);
        return map;
    }

    private static <T> T configOr(java.util.function.Supplier<T> read, T fallback) {
        try {
            return read.get();
        } catch (IllegalStateException notLoaded) {
            return fallback;
        }
    }

    /**
     * Walk every loaded preset and report duplicate action tuples. Legacy presets
     * compare their sorted {@code (effect, amplifier)} pairs across all tiers and
     * polarities (1.7.0: shipped defaults are unique too, so no exemption); spell presets
     * compare {@code (polarity, provider, spell, level, placement)}. Shipped legacy
     * defaults are expected to be unique. Intentional shared-spell mappings are not
     * a defect, so only explicit custom spell presets participate in the spell half
     * — the in-memory catalog reuse of a genuine AOE across instruments is by design.
     */
    private static void auditUniqueness(Collection<AuraPreset> presets) {
        Map<String, List<String>> byTuple = new HashMap<>();
        for (AuraPreset preset : presets) {
            String key = tupleKey(preset);
            byTuple.computeIfAbsent(key, k -> new ArrayList<>()).add(preset.id());
        }
        int duplicateGroups = 0;
        for (Map.Entry<String, List<String>> e : byTuple.entrySet()) {
            if (e.getValue().size() <= 1) continue;
            duplicateGroups++;
            EffectiveInstrumentsMod.LOGGER.warn(
                    "Duplicate aura action tuple {}: shared by {}",
                    e.getKey(), e.getValue());
        }
        if (duplicateGroups == 0) {
            EffectiveInstrumentsMod.LOGGER.debug(
                    "Aura uniqueness audit: {} presets, no duplicate action tuples", presets.size());
        }
    }

    static String tupleKey(AuraPreset preset) {
        // 1.7.0: every aura must have its own effect combination, whatever its tier or
        // polarity, so legacy presets are compared on their sorted effects alone.
        String pol = (preset.isOffensive() ? "off" : "pos") + ":" + new java.util.TreeSet<>(preset.supportedTiers());
        if (preset.action() instanceof AuraAction.SpellCast s) {
            return pol + ":spell:" + s.provider() + ":" + s.spellId() + "@" + s.spellLevel() + ":" + s.placement();
        }
        // Sorted pairs of (effect_id, amplifier) — order-insensitive.
        List<String> parts = new ArrayList<>(preset.effects().size());
        for (AuraPreset.EffectEntry entry : preset.effects()) {
            var effId = BuiltInRegistries.MOB_EFFECT.getKey(entry.effect().value());
            parts.add((effId != null ? effId.toString() : "unknown") + "@" + entry.amplifier());
        }
        Collections.sort(parts);
        return "effects:" + String.join(",", parts);
    }

    @Nullable
    static Map<String, AuraPreset> candidateForTests() {
        return CANDIDATE.get();
    }

    private AuraRegistry() {}
}
