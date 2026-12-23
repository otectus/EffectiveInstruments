package com.crims.effectiveinstruments.config;

import com.crims.effectiveinstruments.data.AuraDataSources;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.fml.loading.FMLPaths;
import net.minecraftforge.registries.ForgeRegistries;

import javax.annotation.Nullable;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Per-instrument durability and repair metadata.
 *
 * <p>1.7.0: assembled from layers like the aura mappings — shipped/datapack files
 * under {@code data/<namespace>/effectiveinstruments/aura/durability/}, then the
 * optional {@code config/effective_instruments/instrument_durability.json} override
 * (server option {@code general.allowConfigOverrides}). Each row is validated on its
 * own: a bad row is reported and the lower layer's row survives. The published map
 * is immutable and replaced atomically by the registry rebuild; a remote client
 * receives the server's map in {@code SyncInstrumentDataS2CPacket}, so bars and
 * tooltips show server values (custom maxima, repair materials) without local files.
 *
 * <p>Row format: {@code {"maxDurability": int, "repairMaterial": "item_id" | "",
 * "repairPerUnit": int}}. A missing {@code maxDurability} uses the server's
 * {@code durability.defaultMax}; a missing {@code repairPerUnit} is a fifth of the
 * maximum; an empty {@code repairMaterial} disables material repair.
 */
public final class InstrumentDurabilityConfig {

    /** Upper bound for a configured maximum; keeps every anvil product inside {@code int}. */
    public static final int MAX_DURABILITY_CAP = 1_000_000;

    /**
     * Durability + repair metadata for one instrument.
     *
     * @param maxDurability  total durability points before the instrument breaks
     * @param repairMaterial item consumed by anvil material repair, or {@code null} (disabled)
     * @param repairPerUnit  durability restored per consumed item
     */
    public record Entry(int maxDurability, @Nullable ResourceLocation repairMaterial, int repairPerUnit) {}

    private static volatile Map<ResourceLocation, Entry> ENTRIES = Map.of();
    private static volatile Map<ResourceLocation, String> SOURCES = Map.of();

    public static Path getFile() {
        return FMLPaths.CONFIGDIR.get().resolve("effective_instruments/instrument_durability.json");
    }

    /** Candidate built by a registry rebuild. */
    public record Candidate(Map<ResourceLocation, Entry> entries, Map<ResourceLocation, String> sources) {}

    /** Assemble every layer. Problems/notes are appended to the given lists. */
    public static Candidate assemble(boolean includeConfig, List<String> problems, List<String> notes) {
        Map<String, Entry> acc = new LinkedHashMap<>();
        Map<String, String> src = new LinkedHashMap<>();
        for (AuraDataSources.Doc doc : AuraDataSources.documents(AuraDataSources.Kind.DURABILITY)) {
            if (doc.json() == null) continue;
            applyDocument(AuraDataSources.object(doc), "datapack " + doc.label(), acc, src, problems, notes);
        }
        if (includeConfig) {
            Path file = getFile();
            if (Files.exists(file)) {
                String source = "config instrument_durability.json";
                try {
                    JsonElement el = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8));
                    applyDocument(el.isJsonObject() ? el.getAsJsonObject() : null, source, acc, src, problems, notes);
                } catch (IOException | JsonParseException | IllegalStateException e) {
                    problems.add(source + ": unreadable (" + e.getMessage() + ") — file ignored");
                }
            }
        }
        Map<ResourceLocation, Entry> out = new LinkedHashMap<>();
        Map<ResourceLocation, String> outSrc = new LinkedHashMap<>();
        for (Map.Entry<String, Entry> e : acc.entrySet()) {
            ResourceLocation rl = new ResourceLocation(e.getKey());
            out.put(rl, e.getValue());
            outSrc.put(rl, src.get(e.getKey()));
        }
        return new Candidate(Collections.unmodifiableMap(out), Collections.unmodifiableMap(outSrc));
    }

    static void applyDocument(@Nullable JsonObject root, String source, Map<String, Entry> acc,
                              Map<String, String> src, List<String> problems, List<String> notes) {
        if (root == null) {
            problems.add(source + ": not a JSON object — file ignored");
            return;
        }
        JsonElement instruments = root.get("instruments");
        if (instruments == null || !instruments.isJsonObject()) {
            problems.add(source + ": missing 'instruments' object — file ignored");
            return;
        }
        for (Map.Entry<String, JsonElement> e : instruments.getAsJsonObject().entrySet()) {
            String key = e.getKey().indexOf(':') < 0 ? "minecraft:" + e.getKey() : e.getKey();
            if (!ResourceLocation.isValidResourceLocation(key)) {
                problems.add(source + ": '" + e.getKey() + "' is not a valid item id — row skipped");
                continue;
            }
            if (!e.getValue().isJsonObject()) {
                problems.add(source + ": '" + key + "' must be an object — row skipped");
                continue;
            }
            String error = null;
            Entry parsed = null;
            try {
                parsed = parseRow(e.getValue().getAsJsonObject(), key, source, problems);
            } catch (IllegalArgumentException ex) {
                error = ex.getMessage();
            }
            if (parsed == null) {
                String kept = acc.containsKey(key) ? " (keeping the row from " + src.get(key) + ")" : "";
                problems.add(source + ": '" + key + "' " + (error == null ? "is invalid" : error) + " — row skipped" + kept);
                continue;
            }
            if (source.startsWith("config ") && acc.containsKey(key) && isShippedDefault(key, parsed)) {
                continue; // 1.7.0: an untouched generated row defers to the datapack row
            }
            if (acc.containsKey(key) && !src.get(key).equals(source)) {
                notes.add("durability '" + key + "': " + source + " overrides " + src.get(key));
            }
            acc.put(key, parsed);
            src.put(key, source);
        }
    }

    private static Entry parseRow(JsonObject obj, String key, String source, List<String> problems) {
        int max;
        if (obj.has("maxDurability")) {
            max = requireInt(obj.get("maxDurability"), "maxDurability");
        } else {
            max = EIServerConfig.getDurabilityDefaultMaxSafe();
        }
        if (max < 1) throw new IllegalArgumentException("maxDurability must be at least 1");
        if (max > MAX_DURABILITY_CAP) {
            problems.add(source + ": '" + key + "' maxDurability " + max + " clamped to " + MAX_DURABILITY_CAP);
            max = MAX_DURABILITY_CAP;
        }
        ResourceLocation material = null;
        if (obj.has("repairMaterial")) {
            JsonElement m = obj.get("repairMaterial");
            if (!m.isJsonPrimitive() || !m.getAsJsonPrimitive().isString()) {
                throw new IllegalArgumentException("repairMaterial must be a string");
            }
            String raw = m.getAsString();
            if (!raw.isEmpty()) {
                if (!ResourceLocation.isValidResourceLocation(raw)) {
                    throw new IllegalArgumentException("repairMaterial '" + raw + "' is not a valid item id");
                }
                ResourceLocation candidate = new ResourceLocation(raw);
                if (!ForgeRegistries.ITEMS.containsKey(candidate)) {
                    problems.add(source + ": '" + key + "' repair material '" + raw
                            + "' is not a registered item — material repair disabled for it");
                } else {
                    material = candidate;
                }
            }
        }
        int perUnit = obj.has("repairPerUnit") ? requireInt(obj.get("repairPerUnit"), "repairPerUnit") : max / 5;
        perUnit = Math.max(1, Math.min(perUnit, max));
        return new Entry(max, material, perUnit);
    }

    private static int requireInt(JsonElement el, String field) {
        if (!el.isJsonPrimitive() || !((JsonPrimitive) el).isNumber()) {
            throw new IllegalArgumentException(field + " must be an integer");
        }
        double d = el.getAsDouble();
        if (d != Math.rint(d) || d < Integer.MIN_VALUE || d > Integer.MAX_VALUE) {
            throw new IllegalArgumentException(field + " must be an integer");
        }
        return (int) d;
    }

    private static boolean isShippedDefault(String key, Entry e) {
        com.crims.effectiveinstruments.aura.ShippedMappings.DurabilityRow r =
                com.crims.effectiveinstruments.aura.ShippedMappings.durability().get(key);
        if (r == null) return false;
        String material = e.repairMaterial() == null ? "" : e.repairMaterial().toString();
        return r.maxDurability() == e.maxDurability() && r.repairPerUnit() == e.repairPerUnit()
                && r.repairMaterial().equals(material);
    }

    public static void publish(Candidate candidate) {
        ENTRIES = candidate.entries();
        SOURCES = candidate.sources();
    }

    /** Remote client: adopt the server's view (never on an integrated server). */
    public static void acceptClientSync(Map<ResourceLocation, Entry> entries) {
        ENTRIES = Collections.unmodifiableMap(new LinkedHashMap<>(entries));
        SOURCES = Map.of();
    }

    public static void clear() {
        ENTRIES = Map.of();
        SOURCES = Map.of();
    }

    @Nullable
    public static Entry get(ResourceLocation itemId) {
        return ENTRIES.get(itemId);
    }

    @Nullable
    public static String sourceOf(ResourceLocation itemId) {
        return SOURCES.get(itemId);
    }

    public static Map<ResourceLocation, Entry> all() {
        return ENTRIES;
    }

    public static int getEntryCount() {
        return ENTRIES.size();
    }

    private InstrumentDurabilityConfig() {}
}
