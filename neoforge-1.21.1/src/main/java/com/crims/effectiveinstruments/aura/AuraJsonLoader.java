package com.crims.effectiveinstruments.aura;

import com.crims.effectiveinstruments.EffectiveInstrumentsMod;
import com.crims.effectiveinstruments.util.ConfigIO;
import com.google.gson.*;
import net.minecraft.core.Holder;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.effect.MobEffect;
import net.neoforged.fml.loading.FMLPaths;
import net.minecraft.core.registries.BuiltInRegistries;

import javax.annotation.Nullable;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.stream.Stream;

public final class AuraJsonLoader {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    /** Hard size limit for one preset file. */
    static final long MAX_FILE_BYTES = 65536;
    /** Upper bound of a declared native spell level (the provider clamps to the spell's legal range). */
    static final int MAX_DECLARED_SPELL_LEVEL = 100;
    /** Upper bound of an action's extra minimum interval (one hour). */
    static final int MAX_ACTION_INTERVAL_TICKS = 72_000;

    public static Path getAurasDir() {
        return FMLPaths.CONFIGDIR.get().resolve("effective_instruments/auras");
    }

    // --- 1.7.0 data model ---
    //
    // Shipped defaults are datapack data in the jar
    // (data/effectiveinstruments/effectiveinstruments/aura/presets/*.json, produced
    // from ShippedAuraDefaults by ShippedDatapackTest). The config directory is an
    // optional override layer (server option general.allowConfigOverrides): nothing
    // is generated, healed or rewritten there any more, so a second launch or reload
    // never changes a file. Files earlier versions generated keep loading as
    // overrides; untouched ones are recognised by their gameplay fingerprint.

    /**
     * Write {@code _README.txt} into the overrides directory when that directory
     * exists and has no README yet. Never creates the directory and never touches
     * a preset file.
     */
    public static void ensureReadme() {
        Path dir = getAurasDir();
        if (!Files.isDirectory(dir) || Files.exists(dir.resolve("_README.txt"))) return;
        try {
            writeReadme(dir);
        } catch (IOException e) {
            EffectiveInstrumentsMod.LOGGER.debug("Could not write aura override README: {}", e.getMessage());
        }
    }

    /** JSON body of a shipped default. Package-private for tests. */
    static JsonObject shippedDefaultJson(ShippedAuraDefaults.ShippedPreset p) {
        JsonObject root = new JsonObject();
        root.addProperty(AuraSchema.FIELD, AuraSchema.GENERATED_LEGACY_VERSION);
        root.addProperty("displayName", p.displayName());
        root.addProperty("description", p.description());
        root.addProperty("color", p.color());
        root.addProperty("enabled", true);
        root.addProperty("durationTicks", p.durationTicks());
        root.addProperty("radius", -1);
        root.addProperty("sortOrder", p.sortOrder());
        if (p.offensive()) {
            root.addProperty("polarity", "negative");
        }
        boolean writeTiers = p.offensive() || p.tier() == ShippedAuraDefaults.Tier.MOBILE;
        if (writeTiers) {
            JsonArray tiers = new JsonArray();
            tiers.add(p.tier() == ShippedAuraDefaults.Tier.STATIONARY ? "stationary" : "mobile");
            root.add("tiers", tiers);
        }
        if (p.showInSelector() != null) {
            root.addProperty("showInSelector", p.showInSelector());
        }
        JsonArray effectsArray = new JsonArray();
        for (ShippedAuraDefaults.Effect e : p.effects()) {
            JsonObject eff = new JsonObject();
            eff.addProperty("effect", e.effectId());
            eff.addProperty("amplifier", e.amplifier());
            effectsArray.add(eff);
        }
        root.add("effects", effectsArray);
        root.addProperty("icon", p.iconPath());
        root.addProperty("iconSelected", p.selectedIconPath());

        JsonObject provenance = new JsonObject();
        provenance.addProperty("generator", EffectiveInstrumentsMod.MODID);
        provenance.addProperty("note",
                "Shipped default. Untouched gameplay fields let Effective Instruments replace this aura's "
                        + "action in memory with its Iron's Spells catalog spell; edit effects/duration/tiers/"
                        + "polarity/radius to keep your own, or set \"provider\": \"legacy\".");
        provenance.addProperty("gameplayFingerprint", GameplayFingerprint.digest(p.fingerprint()));
        root.add("_provenance", provenance);
        return root;
    }

    private static void writeReadme(Path dir) throws IOException {
        String readme = """
                === Effective Instruments — Aura Preset Format (schema 3) ===

                1.7.0: the shipped presets are datapack data inside the mod jar
                (data/effectiveinstruments/effectiveinstruments/aura/presets/<id>.json).
                Datapacks can add or replace presets at
                data/<namespace>/effectiveinstruments/aura/presets/<id>.json.

                Each .json file in THIS folder is an optional override: with the server
                option general.allowConfigOverrides = true (the default) a file here
                replaces the datapack preset with the same ID, or adds a new one.
                Nothing in this folder is generated or rewritten by the mod.
                The filename (without .json) becomes the aura's internal ID
                ([a-z0-9_]+, at most 64 characters).

                --- Fields ---

                schemaVersion (int)     1, 2 or 3. Missing = 1. Newer than 3 is rejected.
                displayName   (string)  Display name shown in the UI
                description   (string)  Tooltip description
                color         (string)  Hex color code without 0x prefix (e.g. "FF8800")
                enabled       (bool)    Whether this aura appears in the selector
                durationTicks (int)     Legacy effects: how long effects last (20 ticks = 1 s).
                                        Spell actions: how long an NPC performs. Never an alias
                                        for spell warmup, cooldown, field lifetime or the native
                                        status-effect duration.
                radius        (int)     Aura range in blocks. -1 = global default (legacy) or the
                                        native spell area (spells). For spells EI may only shrink
                                        the native area, never enlarge it.
                sortOrder     (int)     UI button ordering (lower = further left)
                tiers         (array)   "stationary" and/or "mobile". Missing = ["stationary"]
                polarity      (string)  "positive" (allies) or "negative" (foes). Missing = positive
                showInSelector(bool)    Show in the stationary selector. Missing = stationary tier
                effects       (array)   Legacy payload: potion effects refreshed while playing
                  effect      (string)  Registry name of the effect (see below)
                  amplifier   (int)     Effect level minus 1 (0 = Level I, 1 = Level II, etc.)
                action        (object)  Schema 3: a native spell instead of effects (see below)
                provider      (string)  Schema 3, optional: "auto" (default), "legacy" (never
                                        replace this preset with a spell), or "irons_spells"
                                        (opt a customized shipped preset into its catalog spell)
                icon          (string)  Optional. Resource location for the button icon texture
                iconSelected  (string)  Optional. Resource location for the selected button icon
                _provenance   (object)  Written by the generator; leave it alone.

                A preset must have either a non-empty "effects" list or an "action".
                Having both is rejected as ambiguous.

                If icon/iconSelected are omitted, the button shows the first letter
                of the display name as a fallback (spell actions show the native spell
                icon instead).

                --- Spell action (requires Iron's Spells 'n Spellbooks) ---

                "action": {
                  "type": "irons_spell",
                  "spell": "irons_spellbooks:healing_circle",
                  "spellLevel": 1,                  (clamped to the spell's legal range)
                  "placement": "PERFORMER_GROUND",  (PERFORMER or PERFORMER_GROUND)
                  "minimumIntervalTicks": 100       (extra EI rate limit; native cooldown still applies)
                }

                Only spells with a reviewed EI adapter can run: healing_circle, fortify,
                cleanse, frostwave, heat_surge, shockwave, earthquake, poison_splash.
                Any other spell id loads but is shown as unavailable. Spell-only presets
                are unavailable when Iron's is absent or providerMode=LEGACY — EI never
                invents fallback effects for them.

                --- Shipped defaults and Iron's Spells ---

                The shipped presets are legacy potion-effect definitions. With Iron's
                installed (providerMode=AUTO), every shipped preset whose gameplay fields
                are untouched (in the jar, in a datapack, or here) is replaced IN MEMORY
                by its catalog spell (see /effectiveinstruments spells). Files are never
                rewritten: removing Iron's or selecting providerMode=LEGACY restores the
                effects.

                --- Common Effect IDs ---

                minecraft:regeneration        Regeneration
                minecraft:speed               Speed
                minecraft:haste               Haste (Mining Speed)
                minecraft:strength            Strength
                minecraft:resistance          Resistance
                minecraft:absorption          Absorption
                minecraft:night_vision        Night Vision
                minecraft:fire_resistance     Fire Resistance
                minecraft:water_breathing     Water Breathing
                minecraft:jump_boost          Jump Boost
                minecraft:saturation          Saturation
                minecraft:slow_falling        Slow Falling
                minecraft:luck                Luck
                minecraft:hero_of_the_village Hero of the Village
                minecraft:conduit_power       Conduit Power
                minecraft:dolphins_grace      Dolphin's Grace

                --- Example Custom Aura ---

                Create a file called "fire_ward.json" with:
                {
                  "displayName": "Fire Ward",
                  "description": "Fire Resistance to nearby allies",
                  "color": "FF4400",
                  "enabled": true,
                  "durationTicks": 200,
                  "radius": 12,
                  "sortOrder": 10,
                  "effects": [
                    { "effect": "minecraft:fire_resistance", "amplifier": 0 }
                  ]
                }

                --- Example Spell Aura ---

                Create a file called "sanctuary_song.json" with:
                {
                  "schemaVersion": 3,
                  "displayName": "Sanctuary Song",
                  "description": "Create a healing circle around the musician.",
                  "color": "E9C979",
                  "enabled": true,
                  "tiers": ["stationary"],
                  "polarity": "positive",
                  "radius": -1,
                  "showInSelector": true,
                  "action": {
                    "type": "irons_spell",
                    "spell": "irons_spellbooks:healing_circle",
                    "spellLevel": 1,
                    "placement": "PERFORMER_GROUND",
                    "minimumIntervalTicks": 100
                  }
                }
                """;
        ConfigIO.writeAtomically(dir.resolve("_README.txt"), readme);
    }

    // --- Loading ---

    /** Outcome of parsing one file. */
    public sealed interface ParseOutcome permits ParseOutcome.Ok, ParseOutcome.Skipped, ParseOutcome.Malformed {
        /** Successfully parsed preset. */
        record Ok(AuraPreset preset) implements ParseOutcome {}

        /** Not loadable for a benign reason (future schema, unknown effects only, bad filename). */
        record Skipped(String file, String reason) implements ParseOutcome {}

        /** Structurally invalid edited data — a strict reload keeps the previous snapshot. */
        record Malformed(String file, String reason) implements ParseOutcome {}
    }

    /**
     * Result of a directory scan.
     *
     * @param presets   successfully parsed presets, sorted
     * @param skipped   benign skips ("file: reason")
     * @param malformed structural errors ("file: reason")
     */
    public record LoadReport(List<AuraPreset> presets, List<String> skipped, List<String> malformed) {
        public boolean hasMalformed() {
            return !malformed.isEmpty();
        }
    }

    /** Config-directory override presets (bad files skipped and logged). */
    public static List<AuraPreset> loadAll() {
        return scan().presets();
    }

    /**
     * Scan the config-directory override presets. Never throws; every problem is reported in the
     * returned {@link LoadReport}. Callers decide whether malformed files are fatal
     * (strict reload) or skipped (boot).
     */
    public static LoadReport scan() {
        Path aurasDir = getAurasDir();
        List<AuraPreset> presets = new ArrayList<>();
        List<String> skipped = new ArrayList<>();
        List<String> malformed = new ArrayList<>();
        if (!Files.isDirectory(aurasDir)) {
            // 1.7.0: the directory is an optional override layer; absence is normal.
            return new LoadReport(List.of(), List.of(), List.of());
        }

        try (Stream<Path> files = Files.list(aurasDir)) {
            files.filter(p -> p.toString().endsWith(".json"))
                    .sorted(Comparator.comparing(p -> p.getFileName().toString()))
                    .forEach(file -> {
                        ParseOutcome outcome;
                        try {
                            outcome = parseFile(file);
                        } catch (Exception e) {
                            outcome = new ParseOutcome.Malformed(file.getFileName().toString(),
                                    e.getClass().getSimpleName() + ": " + e.getMessage());
                        }
                        if (outcome instanceof ParseOutcome.Ok ok) {
                            presets.add(ok.preset());
                        } else if (outcome instanceof ParseOutcome.Skipped s) {
                            EffectiveInstrumentsMod.LOGGER.warn("Skipping aura file '{}': {}", s.file(), s.reason());
                            skipped.add(s.file() + ": " + s.reason());
                        } else if (outcome instanceof ParseOutcome.Malformed m) {
                            EffectiveInstrumentsMod.LOGGER.warn("Malformed aura file '{}': {}", m.file(), m.reason());
                            malformed.add(m.file() + ": " + m.reason());
                        }
                    });
        } catch (IOException e) {
            EffectiveInstrumentsMod.LOGGER.error("Failed to scan auras directory", e);
            malformed.add(aurasDir + ": " + e.getMessage());
        }

        // Sort by sortOrder, then alphabetically by ID
        presets.sort(Comparator.<AuraPreset>comparingInt(AuraPreset::sortOrder)
                .thenComparing(AuraPreset::id));

        return new LoadReport(List.copyOf(presets), List.copyOf(skipped), List.copyOf(malformed));
    }

    static ParseOutcome parseFile(Path file) {
        String filename = file.getFileName().toString();
        String id = filename.substring(0, filename.length() - ".json".length());

        if (!isValidPresetId(id)) {
            return new ParseOutcome.Skipped(filename, "non-conforming ID '" + id + "' (expected [a-z0-9_]+, at most 64 characters)");
        }

        try {
            long fileSize = Files.size(file);
            if (fileSize > MAX_FILE_BYTES) {
                return new ParseOutcome.Malformed(filename, "exceeds 64KB (" + fileSize + " bytes)");
            }
        } catch (IOException e) {
            return new ParseOutcome.Malformed(filename, "could not check size: " + e.getMessage());
        }

        String content;
        try {
            content = Files.readString(file, StandardCharsets.UTF_8);
        } catch (IOException e) {
            return new ParseOutcome.Malformed(filename, "could not read: " + e.getMessage());
        }

        JsonObject root;
        try {
            root = GSON.fromJson(content, JsonObject.class);
        } catch (JsonParseException e) {
            return new ParseOutcome.Malformed(filename, "invalid JSON: " + e.getMessage());
        }
        if (root == null) {
            return new ParseOutcome.Malformed(filename, "empty file");
        }
        return parseObject(id, filename, root);
    }

    /** Preset ids are {@code [a-z0-9_]+} and fit the network codec (64 characters). */
    public static boolean isValidPresetId(String id) {
        return id != null && !id.isEmpty() && id.length() <= 64 && id.matches("[a-z0-9_]+");
    }

    /** Parse an already-decoded preset object. Package-private for tests. */
    public static ParseOutcome parseObject(String id, String filename, JsonObject root) {
        // schemaVersion — forward-compat gate. Missing field is treated as v1.
        int schemaVersion = 1;
        if (root.has(AuraSchema.FIELD)) {
            JsonElement v = root.get(AuraSchema.FIELD);
            if (!v.isJsonPrimitive() || !v.getAsJsonPrimitive().isNumber()) {
                return new ParseOutcome.Malformed(filename, "non-integer schemaVersion");
            }
            schemaVersion = v.getAsInt();
            if (schemaVersion > AuraSchema.CURRENT_VERSION) {
                return new ParseOutcome.Skipped(filename, "schemaVersion " + schemaVersion
                        + " is newer than this mod supports (" + AuraSchema.CURRENT_VERSION + ")");
            }
        }

        // displayName
        Component displayName = parseComponent(root, "displayName", id);
        // description
        Component description = parseComponent(root, "description", "");

        // color
        int color;
        try {
            color = Integer.parseUnsignedInt(getStringOrDefault(root, "color", "FFFFFF"), 16);
        } catch (NumberFormatException e) {
            EffectiveInstrumentsMod.LOGGER.warn("Invalid color in '{}', using white", filename);
            color = 0xFFFFFF;
        }

        // enabled
        Boolean enabledVal = optionalBoolean(root, "enabled");
        if (enabledVal == null && root.has("enabled")) {
            return new ParseOutcome.Malformed(filename, "'enabled' must be a boolean");
        }
        boolean enabled = enabledVal == null || enabledVal;

        // durationTicks. 1.4.9 (RECS §2.8): clamp at parse time. Hostile or
        // mistakenly-edited JSON could otherwise queue a 24000-tick (20 min)
        // effect that lingers far past AuraApplicator.clear's expected window.
        Integer rawDuration = optionalInt(root, "durationTicks");
        if (rawDuration == null && root.has("durationTicks")) {
            return new ParseOutcome.Malformed(filename, "'durationTicks' must be an integer");
        }
        int durationTicks = clampField(rawDuration == null ? 160 : rawDuration, 20, 6000, "durationTicks", id);

        // radius. -1 means "use the global default at apply time" (legacy) or "the
        // native spell area" (spells); any other value is clamped to the same [1, 64]
        // range as the server-config DEFAULT_RADIUS knob. Without the clamp, an aura
        // with radius 10000 would inflate the AABB scan to a 20k-cube area and TPS-die.
        Integer rawRadius = optionalInt(root, "radius");
        if (rawRadius == null && root.has("radius")) {
            return new ParseOutcome.Malformed(filename, "'radius' must be an integer");
        }
        int radius = rawRadius == null || rawRadius < 0 ? -1 : clampField(rawRadius, 1, 64, "radius", id);

        // sortOrder
        Integer rawSort = optionalInt(root, "sortOrder");
        int sortOrder = rawSort == null ? 100 : rawSort;

        // provider (schema 3)
        PresetMetadata.ProviderOverride override = PresetMetadata.ProviderOverride.NONE;
        if (root.has("provider")) {
            String raw = root.get("provider").isJsonPrimitive() ? root.get("provider").getAsString() : null;
            override = PresetMetadata.ProviderOverride.fromJson(raw);
            if (override == null) {
                return new ParseOutcome.Malformed(filename,
                        "unknown provider '" + raw + "' (expected auto, legacy or irons_spells)");
            }
        }

        // action (schema 3)
        AuraAction.SpellCast spellAction = null;
        if (root.has("action")) {
            if (!root.get("action").isJsonObject()) {
                return new ParseOutcome.Malformed(filename, "'action' must be an object");
            }
            ActionParse ap = parseAction(root.getAsJsonObject("action"));
            if (ap.error() != null) {
                return new ParseOutcome.Malformed(filename, ap.error());
            }
            spellAction = ap.action();
        }

        // effects
        boolean declaresEffects = root.has("effects") && root.get("effects").isJsonArray()
                && root.getAsJsonArray("effects").size() > 0;
        if (root.has("effects") && !root.get("effects").isJsonArray()) {
            return new ParseOutcome.Malformed(filename, "'effects' must be an array");
        }
        if (spellAction != null && declaresEffects) {
            return new ParseOutcome.Malformed(filename,
                    "declares both an active 'action' and 'effects' — ambiguous; remove one of them");
        }
        List<AuraPreset.EffectEntry> effects = new ArrayList<>();
        if (declaresEffects) {
            for (JsonElement elem : root.getAsJsonArray("effects")) {
                if (!elem.isJsonObject()) continue;
                JsonObject effObj = elem.getAsJsonObject();
                String effectId = getStringOrDefault(effObj, "effect", "");
                if (effectId.isEmpty()) continue;
                ResourceLocation effectRl = ResourceLocation.tryParse(effectId);
                if (effectRl == null) {
                    return new ParseOutcome.Malformed(filename, "invalid effect id '" + effectId + "'");
                }

                Holder<MobEffect> mobEffect = BuiltInRegistries.MOB_EFFECT.getHolder(effectRl).orElse(null);
                if (mobEffect == null) {
                    EffectiveInstrumentsMod.LOGGER.warn("Unknown effect '{}' in aura '{}', skipping", effectId, id);
                    continue;
                }

                Integer rawAmplifier = optionalInt(effObj, "amplifier");
                int amp0 = rawAmplifier == null ? 0 : rawAmplifier;
                int amplifier = Math.max(0, Math.min(amp0, 4));
                if (amp0 != amplifier) {
                    EffectiveInstrumentsMod.LOGGER.warn(
                            "Aura '{}': effect '{}' amplifier {} clamped to {} (valid range 0-4)",
                            id, effectId, amp0, amplifier);
                }
                effects.add(new AuraPreset.EffectEntry(mobEffect, amplifier));
            }
        }

        if (spellAction == null && effects.isEmpty()) {
            return new ParseOutcome.Skipped(filename, "no valid effects and no action");
        }

        // icon (optional)
        ResourceLocation iconTexture = parseOptionalResourceLocation(root, "icon");
        ResourceLocation selectedIconTexture = parseOptionalResourceLocation(root, "iconSelected");

        // tiers (optional). Missing field → stationary-only (pre-1.3.0 behavior).
        Set<BuffTier> supportedTiers = parseTiers(root, id);

        // showInSelector (optional). Default: visible iff this preset supports the stationary tier.
        Boolean sel = optionalBoolean(root, "showInSelector");
        boolean showInSelector = sel != null ? sel : supportedTiers.contains(BuffTier.STATIONARY);

        // polarity (optional, 1.4.0+). Missing/unknown → positive (pre-1.4.0 behavior).
        Polarity polarity = parsePolarity(root, id);

        // provenance + replacement-layer facts
        String fingerprint = GameplayFingerprint.of(root);
        String declaredDigest = null;
        if (root.has("_provenance") && root.get("_provenance").isJsonObject()) {
            JsonObject prov = root.getAsJsonObject("_provenance");
            if (prov.has("gameplayFingerprint") && prov.get("gameplayFingerprint").isJsonPrimitive()) {
                declaredDigest = prov.get("gameplayFingerprint").getAsString();
            }
        }
        boolean descriptionIsDefault = false;
        boolean iconIsDefault = false;
        Optional<ShippedAuraDefaults.ShippedPreset> shipped = ShippedAuraDefaults.byId(id);
        if (shipped.isPresent()) {
            String descRaw = root.has("description") && root.get("description").isJsonPrimitive()
                    ? root.get("description").getAsString() : null;
            descriptionIsDefault = shipped.get().description().equals(descRaw);
            String iconRaw = root.has("icon") && root.get("icon").isJsonPrimitive()
                    ? root.get("icon").getAsString() : null;
            iconIsDefault = iconRaw == null || shipped.get().iconPath().equals(iconRaw);
        }
        PresetMetadata meta = new PresetMetadata(schemaVersion, override, fingerprint, declaredDigest,
                descriptionIsDefault, iconIsDefault);

        AuraAction action = spellAction != null ? spellAction : new AuraAction.LegacyEffects(effects);
        return new ParseOutcome.Ok(new AuraPreset(
                id, displayName, description, color, spellAction != null ? List.of() : effects,
                durationTicks, radius, enabled, sortOrder,
                iconTexture, selectedIconTexture,
                supportedTiers, showInSelector,
                polarity, action, meta
        ));
    }

    /** Parsed action or a structural error message. */
    record ActionParse(@Nullable AuraAction.SpellCast action, @Nullable String error) {}

    /** Validate and parse a schema-3 {@code action} object. Package-private for tests. */
    static ActionParse parseAction(JsonObject obj) {
        String type = getStringOrDefault(obj, "type", "");
        if (!AuraAction.SpellCast.TYPE_IRONS.equals(type)) {
            return new ActionParse(null, "unsupported action type '" + type + "' (expected '"
                    + AuraAction.SpellCast.TYPE_IRONS + "')");
        }
        String spell = getStringOrDefault(obj, "spell", "");
        if (spell.isEmpty() || ResourceLocation.tryParse(spell) == null || spell.indexOf(':') < 0) {
            return new ActionParse(null, "action.spell must be a namespaced resource id, got '" + spell + "'");
        }
        int level = 1;
        if (obj.has("spellLevel")) {
            Integer l = optionalInt(obj, "spellLevel");
            if (l == null || l < 1 || l > MAX_DECLARED_SPELL_LEVEL) {
                return new ActionParse(null, "action.spellLevel must be an integer in 1.." + MAX_DECLARED_SPELL_LEVEL);
            }
            level = l;
        }
        AuraAction.Placement placement = AuraAction.Placement.PERFORMER;
        if (obj.has("placement")) {
            String raw = obj.get("placement").isJsonPrimitive() ? obj.get("placement").getAsString() : null;
            placement = AuraAction.Placement.fromJson(raw);
            if (placement == null) {
                return new ActionParse(null, "action.placement must be PERFORMER or PERFORMER_GROUND");
            }
        } else if (com.crims.effectiveinstruments.spell.DefaultSpellCatalog.CatalogSpell.bySpellId(spell)
                .map(com.crims.effectiveinstruments.spell.DefaultSpellCatalog.CatalogSpell::groundPlaced)
                .orElse(false)) {
            placement = AuraAction.Placement.PERFORMER_GROUND;
        }
        int interval = 0;
        if (obj.has("minimumIntervalTicks")) {
            Integer i = optionalInt(obj, "minimumIntervalTicks");
            if (i == null || i < 0 || i > MAX_ACTION_INTERVAL_TICKS) {
                return new ActionParse(null, "action.minimumIntervalTicks must be an integer in 0.." + MAX_ACTION_INTERVAL_TICKS);
            }
            interval = i;
        }
        return new ActionParse(new AuraAction.SpellCast(AuraAction.SpellCast.PROVIDER_IRONS,
                ResourceLocation.parse(spell), level, placement, interval), null);
    }

    private static Polarity parsePolarity(JsonObject root, String auraId) {
        if (!root.has("polarity") || !root.get("polarity").isJsonPrimitive()) {
            return Polarity.POSITIVE;
        }
        String raw = root.get("polarity").getAsString();
        Polarity parsed = Polarity.fromJson(raw);
        if (parsed == null) {
            EffectiveInstrumentsMod.LOGGER.warn(
                    "Aura '{}' declares unknown polarity '{}', defaulting to positive",
                    auraId, raw);
            return Polarity.POSITIVE;
        }
        return parsed;
    }

    private static Set<BuffTier> parseTiers(JsonObject root, String auraId) {
        if (!root.has("tiers") || !root.get("tiers").isJsonArray()) {
            return EnumSet.of(BuffTier.STATIONARY);
        }
        EnumSet<BuffTier> tiers = EnumSet.noneOf(BuffTier.class);
        for (JsonElement elem : root.getAsJsonArray("tiers")) {
            if (!elem.isJsonPrimitive()) continue;
            BuffTier parsed = BuffTier.fromJson(elem.getAsString());
            if (parsed != null) {
                tiers.add(parsed);
            } else {
                EffectiveInstrumentsMod.LOGGER.warn(
                        "Aura '{}' declares unknown tier '{}', ignoring",
                        auraId, elem.getAsString());
            }
        }
        if (tiers.isEmpty()) {
            EffectiveInstrumentsMod.LOGGER.warn(
                    "Aura '{}' has empty 'tiers' array after parsing, defaulting to stationary", auraId);
            return EnumSet.of(BuffTier.STATIONARY);
        }
        return tiers;
    }

    private static Component parseComponent(JsonObject root, String key, String fallback) {
        if (!root.has(key)) return Component.literal(fallback);

        JsonElement elem = root.get(key);
        if (elem.isJsonPrimitive()) {
            return Component.literal(elem.getAsString());
        }
        // Attempt to parse as a full MC component (e.g. {"translate":"..."})
        try {
            Component parsed = Component.Serializer.fromJson(elem, RegistryAccess.EMPTY);
            return parsed != null ? parsed : Component.literal(fallback);
        } catch (Exception e) {
            return Component.literal(fallback);
        }
    }

    private static String getStringOrDefault(JsonObject obj, String key, String def) {
        return obj.has(key) && obj.get(key).isJsonPrimitive() ? obj.get(key).getAsString() : def;
    }

    @Nullable
    private static Integer optionalInt(JsonObject obj, String key) {
        if (!obj.has(key)) return null;
        JsonElement el = obj.get(key);
        if (!el.isJsonPrimitive() || !el.getAsJsonPrimitive().isNumber()) return null;
        double d = el.getAsDouble();
        if (Double.isNaN(d) || Double.isInfinite(d) || d != Math.rint(d)) return null;
        if (d > Integer.MAX_VALUE || d < Integer.MIN_VALUE) return null;
        return (int) d;
    }

    @Nullable
    private static Boolean optionalBoolean(JsonObject obj, String key) {
        if (!obj.has(key)) return null;
        JsonElement el = obj.get(key);
        if (!el.isJsonPrimitive() || !el.getAsJsonPrimitive().isBoolean()) return null;
        return el.getAsBoolean();
    }

    /**
     * Clamp a JSON-supplied int into a sane range, logging a WARN when the
     * input was outside it. Used at parse time for fields whose unbounded
     * values can do real damage (radius -> AABB scan area, durationTicks ->
     * effect linger past the cleanup window). Returning the clamped value
     * keeps the rest of the pipeline trusting its inputs.
     */
    private static int clampField(int raw, int min, int max, String fieldName, String presetId) {
        int clamped = Math.max(min, Math.min(raw, max));
        if (clamped != raw) {
            EffectiveInstrumentsMod.LOGGER.warn(
                    "Aura '{}': field '{}' value {} clamped to {} (valid range {}-{})",
                    presetId, fieldName, raw, clamped, min, max);
        }
        return clamped;
    }

    @Nullable
    private static ResourceLocation parseOptionalResourceLocation(JsonObject obj, String key) {
        if (!obj.has(key) || !obj.get(key).isJsonPrimitive()) return null;
        String val = obj.get(key).getAsString();
        if (val.isEmpty()) return null;
        return ResourceLocation.tryParse(val);
    }

    private AuraJsonLoader() {}
}
