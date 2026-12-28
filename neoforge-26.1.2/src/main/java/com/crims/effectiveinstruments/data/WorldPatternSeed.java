package com.crims.effectiveinstruments.data;

import com.crims.effectiveinstruments.EffectiveInstrumentsMod;
import com.crims.effectiveinstruments.util.ConfigIO;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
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
import java.security.SecureRandom;
import java.time.Instant;

/**
 * 1.8.0: server-owned world pattern seed persisted in
 * {@code <world>/effectiveinstruments/pattern_seed.json}.
 *
 * <p>Design invariants:
 * <ul>
 *   <li>Completely independent of {@code ServerLevel.getSeed()} so generated
 *       musical patterns never leak or depend on the Minecraft worldgen seed.</li>
 *   <li>Never transmitted over the network; clients receive only resolved note
 *       tokens (when {@code HintVisibility == FULL}) or pattern lengths.</li>
 *   <li>Lazily persisted on first generated-pattern resolution or explicit operator
 *       seed command so untouched 1.7.x legacy worlds incur zero extra files, while
 *       any world using generated patterns preserves identical sequences across
 *       {@code /reload} and full server restarts.</li>
 * </ul>
 */
public final class WorldPatternSeed {

    private static final int SCHEMA_VERSION = 1;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final SecureRandom RNG = new SecureRandom();

    @Nullable
    private static Path file;
    private static long currentSeed = 0L;
    private static int generation = 1;
    private static boolean persisted = false;

    /** Load existing seed or allocate an in-memory seed at {@code ServerAboutToStartEvent}. */
    public static synchronized void load(MinecraftServer server) {
        file = server.getWorldPath(LevelResource.ROOT)
                .resolve(EffectiveInstrumentsMod.MODID)
                .resolve("pattern_seed.json");
        currentSeed = nextNonZeroSeed();
        generation = 1;
        persisted = false;
        if (!Files.exists(file)) return;
        try {
            JsonElement el = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8));
            if (!el.isJsonObject()) throw new IllegalStateException("not a JSON object");
            JsonObject o = el.getAsJsonObject();
            if (o.has("seedHex") && o.get("seedHex").isJsonPrimitive()) {
                currentSeed = Long.parseUnsignedLong(o.get("seedHex").getAsString(), 16);
            } else if (o.has("seed") && o.get("seed").isJsonPrimitive()) {
                currentSeed = o.get("seed").getAsLong();
            }
            if (currentSeed == 0L) currentSeed = nextNonZeroSeed();
            if (o.has("generation") && o.get("generation").isJsonPrimitive()) {
                generation = Math.max(1, o.get("generation").getAsInt());
            }
            persisted = true;
        } catch (Exception e) {
            EffectiveInstrumentsMod.LOGGER.error(
                    "Ignoring unreadable pattern seed {} (allocated fresh seed): {}", file, e.getMessage());
        }
    }

    /** Clear loaded world state at {@code ServerStoppedEvent}. */
    public static synchronized void unload() {
        file = null;
        currentSeed = 0L;
        generation = 1;
        persisted = false;
    }

    /** Current server-owned pattern seed (allocating a non-zero transient seed in unit tests if needed). */
    public static synchronized long currentSeed() {
        if (currentSeed == 0L) currentSeed = 0x517CC1B727220A95L;
        return currentSeed;
    }

    public static synchronized int generation() {
        return generation;
    }

    public static synchronized boolean isPersisted() {
        return persisted;
    }

    @Nullable
    public static synchronized Path file() {
        return file;
    }

    /** Short non-reversible public fingerprint (first 4 hex chars of SHA-ish mix) for operator status lines. */
    public static synchronized String shortFingerprint() {
        long z = currentSeed();
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        z = z ^ (z >>> 31);
        return String.format("%08x", (int) z) + "#g" + generation;
    }

    /** Persist the current seed to disk if a world is loaded and generated patterns are actually in use. */
    public static synchronized void ensurePersisted(String reason) {
        if (persisted || file == null) return;
        try {
            save(reason);
        } catch (IOException e) {
            EffectiveInstrumentsMod.LOGGER.warn("Failed to persist pattern seed {}: {}", file, e.getMessage());
        }
    }

    /** Explicitly reroll the world pattern seed and save atomically (operator command). */
    public static synchronized long reroll(String by) throws IOException {
        long next;
        do {
            next = nextNonZeroSeed();
        } while (next == currentSeed);
        currentSeed = next;
        generation++;
        save(by);
        return currentSeed;
    }

    /** Explicitly set a deterministic pattern seed and save atomically (operator command). */
    public static synchronized void setSeed(long seed, String by) throws IOException {
        currentSeed = seed == 0L ? 1L : seed;
        generation++;
        save(by);
    }

    private static void save(String by) throws IOException {
        if (file == null) throw new IOException("no world loaded");
        if (currentSeed == 0L) currentSeed = nextNonZeroSeed();
        JsonObject o = new JsonObject();
        o.addProperty("schemaVersion", SCHEMA_VERSION);
        o.addProperty("algorithmVersion", com.crims.effectiveinstruments.melody.PatternGenerator.ALGORITHM_VERSION);
        o.addProperty("seedHex", String.format("%016x", currentSeed));
        o.addProperty("generation", generation);
        o.addProperty("updatedAt", Instant.now().toString());
        o.addProperty("updatedBy", by);
        Files.createDirectories(file.getParent());
        ConfigIO.writeAtomically(file, GSON.toJson(o) + "\n");
        persisted = true;
    }

    private static long nextNonZeroSeed() {
        long s;
        do {
            s = RNG.nextLong();
        } while (s == 0L);
        return s;
    }

    private WorldPatternSeed() {}
}
