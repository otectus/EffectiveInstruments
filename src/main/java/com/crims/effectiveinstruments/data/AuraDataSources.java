package com.crims.effectiveinstruments.data;

import com.crims.effectiveinstruments.EffectiveInstrumentsMod;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * 1.7.0: the datapack half of the aura data, exactly as the last server resource
 * reload delivered it. {@link AuraDataReloadListener} replaces it wholesale; the
 * registry rebuild ({@link com.crims.effectiveinstruments.aura.AuraRegistry#rebuild})
 * reads it together with the optional config-directory overrides and the world's
 * operator overrides.
 *
 * <p>Layout (matching the published 1.6.0 build): every JSON file under
 * {@code data/<namespace>/effectiveinstruments/aura/} with one of four kinds as its
 * first path segment — {@code presets/<id>.json},
 * {@code instrument_map/<file>.json}, {@code mobile_instrument_map/<file>.json},
 * {@code durability/<file>.json}.
 *
 * <p>Collision rule. The same resource location in two packs is resolved by
 * Minecraft's pack order before it reaches us (the higher pack wins, as for any
 * datapack file). Different namespaces that define the same preset id or the same
 * instrument key are ordered here: the shipped {@code effectiveinstruments}
 * namespace first, then every other namespace alphabetically, later entries
 * winning. The registry logs every cross-namespace replacement with both sources,
 * so pack order is never silently rewritten.
 */
public final class AuraDataSources {

    public static final String ROOT = "effectiveinstruments/aura";

    /**
     * One datapack JSON document with its full resource location. {@code json} is
     * {@code null} for a file that could not be read or parsed; {@code error} says why.
     */
    public record Doc(ResourceLocation location, String kindPath, @javax.annotation.Nullable JsonElement json,
                      @javax.annotation.Nullable String error) {
        /** e.g. {@code mypack:presets/fire_ward} → readable source label. */
        public String label() {
            return location.getNamespace() + ":" + ROOT + "/" + kindPath + ".json";
        }
    }

    public enum Kind {
        PRESETS("presets/"),
        INSTRUMENT_MAP("instrument_map/"),
        MOBILE_INSTRUMENT_MAP("mobile_instrument_map/"),
        DURABILITY("durability/");

        final String prefix;

        Kind(String prefix) {
            this.prefix = prefix;
        }
    }

    private record Captured(Map<ResourceLocation, JsonElement> raw, Map<ResourceLocation, String> errors,
                            boolean received) {}

    private static volatile Captured captured = new Captured(Map.of(), Map.of(), false);

    /** Replace the captured datapack data (server resource reload). */
    public static void accept(Map<ResourceLocation, JsonElement> map, Map<ResourceLocation, String> errors) {
        captured = new Captured(Map.copyOf(map), Map.copyOf(errors), true);
        EffectiveInstrumentsMod.LOGGER.debug("Captured {} Effective Instruments datapack aura file(s)", map.size());
    }

    /** True once a server resource reload delivered the datapack data. */
    public static boolean received() {
        return captured.received();
    }

    /** Forget the captured data (server stopped). */
    public static void clear() {
        captured = new Captured(Map.of(), Map.of(), false);
    }

    /** Documents of one kind in collision order (shipped namespace first, then alphabetical). */
    public static List<Doc> documents(Kind kind) {
        Captured c = captured;
        return documents(c.raw(), c.errors(), kind);
    }

    /** Pure variant for tests. */
    public static List<Doc> documents(Map<ResourceLocation, JsonElement> raw, Map<ResourceLocation, String> errors,
                                      Kind kind) {
        List<Doc> out = new ArrayList<>();
        for (Map.Entry<ResourceLocation, JsonElement> e : raw.entrySet()) {
            String path = e.getKey().getPath();
            if (!path.startsWith(kind.prefix)) continue;
            out.add(new Doc(e.getKey(), path, e.getValue(), null));
        }
        for (Map.Entry<ResourceLocation, String> e : errors.entrySet()) {
            String path = e.getKey().getPath();
            if (!path.startsWith(kind.prefix) || raw.containsKey(e.getKey())) continue;
            out.add(new Doc(e.getKey(), path, null, e.getValue()));
        }
        out.sort(collisionOrder());
        return out;
    }

    /** Shipped namespace first, then namespace, then path — later wins. */
    public static Comparator<Doc> collisionOrder() {
        return Comparator.<Doc, Boolean>comparing(d -> !EffectiveInstrumentsMod.MODID.equals(d.location().getNamespace()))
                .thenComparing(d -> d.location().getNamespace())
                .thenComparing(d -> d.location().getPath());
    }

    /** Short preset id from a {@code presets/<id>} path. */
    public static String presetId(Doc doc) {
        return doc.kindPath().substring(Kind.PRESETS.prefix.length());
    }

    /** Root object or {@code null} for a non-object document. */
    public static JsonObject object(Doc doc) {
        return doc.json() != null && doc.json().isJsonObject() ? doc.json().getAsJsonObject() : null;
    }

    private AuraDataSources() {}
}
