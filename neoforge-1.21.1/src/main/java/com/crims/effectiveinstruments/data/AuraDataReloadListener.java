package com.crims.effectiveinstruments.data;

import com.crims.effectiveinstruments.EffectiveInstrumentsMod;
import com.crims.effectiveinstruments.config.EIServerConfig;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimplePreparableReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;

import java.io.Reader;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 1.7.0: server resource reload listener for
 * {@code data/<namespace>/effectiveinstruments/aura/**}. Reconstructs the published
 * 1.6.0 datapack loader with two changes:
 * <ul>
 *   <li>It only <em>captures</em> the data. The registry is rebuilt from it when the
 *       SERVER config is available — immediately for {@code /reload}, and from
 *       {@code ServerAboutToStartEvent} on world start (datapacks load before the
 *       SERVER config, so building here at first start would read config fallbacks,
 *       e.g. the early {@code allowConfigOverrides} default, instead of the
 *       configured values).</li>
 *   <li>Unreadable or invalid JSON is reported with its resource location and kept
 *       out of the captured data, instead of disappearing silently; the rebuild then
 *       keeps the previous valid version of that preset.</li>
 * </ul>
 */
public final class AuraDataReloadListener extends SimplePreparableReloadListener<AuraDataReloadListener.Prepared> {

    /** Parsed documents and per-file read errors. */
    public record Prepared(Map<ResourceLocation, JsonElement> documents, Map<ResourceLocation, String> errors) {}

    private static volatile List<String> lastErrors = List.of();

    /** Read/parse errors from the last resource reload ("location: reason"). */
    public static List<String> lastErrors() {
        return lastErrors;
    }

    @Override
    protected Prepared prepare(ResourceManager manager, ProfilerFiller profiler) {
        Map<ResourceLocation, JsonElement> docs = new HashMap<>();
        Map<ResourceLocation, String> errors = new HashMap<>();
        String root = AuraDataSources.ROOT + "/";
        for (Map.Entry<ResourceLocation, Resource> e
                : manager.listResources(AuraDataSources.ROOT, rl -> rl.getPath().endsWith(".json")).entrySet()) {
            ResourceLocation file = e.getKey();
            String path = file.getPath();
            String relative = path.substring(root.length(), path.length() - ".json".length());
            ResourceLocation key = ResourceLocation.fromNamespaceAndPath(file.getNamespace(), relative);
            try (Reader reader = e.getValue().openAsReader()) {
                docs.put(key, JsonParser.parseReader(reader));
            } catch (Exception ex) {
                errors.put(key, "unreadable JSON in pack " + e.getValue().sourcePackId() + ": " + ex.getMessage());
            }
        }
        return new Prepared(docs, Map.copyOf(errors));
    }

    @Override
    protected void apply(Prepared prepared, ResourceManager manager, ProfilerFiller profiler) {
        AuraDataSources.accept(prepared.documents(), prepared.errors());
        List<String> errs = new ArrayList<>();
        for (Map.Entry<ResourceLocation, String> err : prepared.errors().entrySet()) {
            errs.add(err.getKey() + ": " + err.getValue());
            EffectiveInstrumentsMod.LOGGER.error("Effective Instruments datapack file {}: {}", err.getKey(), err.getValue());
        }
        lastErrors = List.copyOf(errs);
        // A live /reload: the rebuild runs from OnDatapackSyncEvent, after every
        // other reload listener (including Iron's spell configuration) finished, so
        // one publish covers both. First world start: ServerAboutToStartEvent
        // rebuilds with the real SERVER config.
        pendingRebuild = EIServerConfig.isLoaded();
    }

    private static volatile boolean pendingRebuild;

    /** Consume the "datapack data changed during a live reload" flag. */
    public static boolean consumePendingRebuild() {
        boolean was = pendingRebuild;
        pendingRebuild = false;
        return was;
    }
}
