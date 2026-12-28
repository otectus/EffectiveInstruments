package com.crims.effectiveinstruments.data;

import com.crims.effectiveinstruments.EffectiveInstrumentsMod;
import com.crims.effectiveinstruments.aura.AuraSchema;
import com.crims.effectiveinstruments.aura.BuffTier;
import com.crims.effectiveinstruments.util.ConfigIO;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;

import javax.annotation.Nullable;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;

/**
 * 1.7.0: world-scoped operator edits of the instrument mappings (handoff §8A),
 * stored in {@code <world>/effectiveinstruments/mapping_overrides.json}.
 *
 * <p>Precedence: these rows are the top layer — above datapacks and the config
 * override files — for as long as the server option
 * {@code general.allowOperatorMappingEdits} is true. With it false the file is
 * ignored (never deleted), which is the lock for curated packs.
 *
 * <p>Each change pushes the previous state onto a bounded history so
 * {@code /effectiveinstruments mapping undo} restores the previous edit. The file is
 * a plain JSON document so it can be read at {@code ServerAboutToStartEvent}, before
 * any level (and therefore any {@code SavedData}) exists. Server thread only.
 */
public final class WorldMappingOverrides {

    public static final String SOURCE_LABEL = "operator override";
    private static final int HISTORY_LIMIT = 10;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    @Nullable
    private static Path file;
    private static JsonObject state = empty();

    private static JsonObject empty() {
        JsonObject o = new JsonObject();
        o.addProperty("schemaVersion", 1);
        o.add("stationary", new JsonObject());
        o.add("mobile", new JsonObject());
        o.add("history", new JsonArray());
        return o;
    }

    /** Read the world's file (server about to start). A broken file is reported and treated as empty. */
    public static void load(MinecraftServer server) {
        file = server.getWorldPath(LevelResource.ROOT).resolve(EffectiveInstrumentsMod.MODID).resolve("mapping_overrides.json");
        state = empty();
        if (!Files.exists(file)) return;
        try {
            JsonElement el = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8));
            if (!el.isJsonObject()) throw new IllegalStateException("not a JSON object");
            JsonObject o = el.getAsJsonObject();
            for (String k : List.of("stationary", "mobile")) {
                if (!o.has(k) || !o.get(k).isJsonObject()) o.add(k, new JsonObject());
            }
            if (!o.has("history") || !o.get("history").isJsonArray()) o.add("history", new JsonArray());
            state = o;
        } catch (Exception e) {
            EffectiveInstrumentsMod.LOGGER.error("Ignoring unreadable operator mapping overrides {}: {}", file, e.getMessage());
        }
    }

    /** Forget the loaded world (server stopped). */
    public static void unload() {
        file = null;
        state = empty();
    }

    /** The tier's rows as a mapping document (schema 2, or schema 3 when pattern fields are present), or {@code null} when there are none. */
    @Nullable
    public static JsonObject layer(BuffTier tier) {
        JsonObject rows = state.getAsJsonObject(key(tier));
        if (rows.size() == 0) return null;
        JsonObject doc = rows.deepCopy();
        doc.addProperty(AuraSchema.FIELD, hasPatternFields(rows)
                ? AuraSchema.MAPPING_SUPPORTED_VERSION
                : AuraSchema.MAPPING_VERSION);
        return doc;
    }

    public static boolean hasPatternFields(JsonObject rows) {
        for (var e : rows.entrySet()) {
            if (!e.getValue().isJsonObject()) continue;
            JsonObject o = e.getValue().getAsJsonObject();
            if (o.has("activationPolicy") || o.has("unverifiedFallback") || o.has("hintVisibility")
                    || o.has("latchScope") || o.has("noteDomain") || o.has("patterns") || o.has("generatePatterns")) {
                return true;
            }
        }
        return false;
    }

    /** Current row for one instrument, or {@code null}. */
    @Nullable
    public static JsonObject row(BuffTier tier, String instrument) {
        JsonElement e = state.getAsJsonObject(key(tier)).get(instrument);
        return e != null && e.isJsonObject() ? e.getAsJsonObject().deepCopy() : null;
    }

    /**
     * Set ({@code row != null}) or remove one instrument's override and save.
     *
     * @param by operator name recorded in the history
     */
    public static void put(BuffTier tier, String instrument, @Nullable JsonObject row, String by) throws IOException {
        pushHistory(by);
        JsonObject rows = state.getAsJsonObject(key(tier));
        if (row == null) rows.remove(instrument);
        else rows.add(instrument, row.deepCopy());
        save();
    }

    /** Restore the state before the most recent change. False when there is no history. */
    public static boolean undo() throws IOException {
        JsonArray history = state.getAsJsonArray("history");
        if (history.size() == 0) return false;
        JsonObject previous = history.remove(0).getAsJsonObject();
        state.add("stationary", previous.has("stationary") ? previous.get("stationary") : new JsonObject());
        state.add("mobile", previous.has("mobile") ? previous.get("mobile") : new JsonObject());
        save();
        return true;
    }

    public static int historySize() {
        return state.getAsJsonArray("history").size();
    }

    public static int rowCount(BuffTier tier) {
        return state.getAsJsonObject(key(tier)).size();
    }

    @Nullable
    public static Path file() {
        return file;
    }

    private static void pushHistory(String by) {
        JsonObject snapshot = new JsonObject();
        snapshot.addProperty("time", Instant.now().toString());
        snapshot.addProperty("by", by);
        snapshot.add("stationary", state.getAsJsonObject("stationary").deepCopy());
        snapshot.add("mobile", state.getAsJsonObject("mobile").deepCopy());
        JsonArray history = state.getAsJsonArray("history");
        JsonArray next = new JsonArray();
        next.add(snapshot);
        for (int i = 0; i < history.size() && next.size() < HISTORY_LIMIT; i++) next.add(history.get(i));
        state.add("history", next);
    }

    private static void save() throws IOException {
        if (file == null) throw new IOException("no world loaded");
        Files.createDirectories(file.getParent());
        ConfigIO.writeAtomically(file, GSON.toJson(state));
    }

    private static String key(BuffTier tier) {
        return tier == BuffTier.MOBILE ? "mobile" : "stationary";
    }

    private WorldMappingOverrides() {}
}
