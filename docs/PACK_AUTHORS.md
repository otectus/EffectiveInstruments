# Pack authors

Effective Instruments (`1.7.0+`) ships all 84 aura presets, 42 instrument mappings, and 42 durability definitions as **datapack data**. Any datapack can add, modify, or replace presets, mappings, durability rows, and entity tags without touching code:

- **1.20.1 (Forge):** `pack.mcmeta` `"pack_format": 15`, plural tag folders (`tags/items/`, `tags/entity_types/`).
- **1.21.1 (NeoForge):** `pack.mcmeta` `"pack_format": 34` with `"supported_formats": [34, 48]` (data pack format `48`), singular tag folders (`tags/item/`, `tags/entity_type/`).
- **26.1.2 (NeoForge):** `pack.mcmeta` `"min_format": 84, "max_format": 101`, singular tag folders (`tags/item/`, `tags/entity_type/`).

## Data loading layers and precedence

Data is assembled atomically (lowest layer first, higher layer replaces lower entries by ID/instrument key):

1. **Shipped datapack** — `data/effectiveinstruments/effectiveinstruments/aura/{presets,instrument_map,mobile_instrument_map,durability}/...` inside the mod JAR.
2. **Custom datapacks** — `data/<namespace>/effectiveinstruments/aura/...` inside `<world>/datapacks/<pack>` (ordered: `effectiveinstruments` namespace first, then remaining namespaces alphabetically; same `ResourceLocation` in a higher pack replaces the lower one per vanilla pack order).
3. **Config overrides** *(when `general.allowConfigOverrides = true`)* — `config/effective_instruments/{auras/*.json, instrument_auras.json, mobile_instrument_auras.json, instrument_durability.json}`. Rows/files matching an untouched shipped default defer to the datapack layer.
4. **World operator edits** *(when `general.allowOperatorMappingEdits = true`)* — `<world>/effectiveinstruments/mapping_overrides.json` created by `/effectiveinstruments mapping`.

> [!NOTE]
> **Row-isolated & strict reloads:** A malformed row in a mapping, durability, or classification file is reported with its source and skipped while keeping the lower layer's valid row. On `/effectiveinstruments reload`, malformed preset files keep their previous valid version and an empty/broken candidate rejects the entire reload cleanly without dropping live data.

| Content type | Datapack path | Config override path | Applies on |
|---|---|---|---|
| Aura presets | `data/<ns>/effectiveinstruments/aura/presets/<id>.json` | `config/effective_instruments/auras/<id>.json` | World load, `/reload`, `/effectiveinstruments reload` |
| Stationary mappings | `data/<ns>/effectiveinstruments/aura/instrument_map/<file>.json` | `config/effective_instruments/instrument_auras.json` | World load, `/reload`, `/effectiveinstruments reload` |
| Mobile mappings | `data/<ns>/effectiveinstruments/aura/mobile_instrument_map/<file>.json` | `config/effective_instruments/mobile_instrument_auras.json` | World load, `/reload`, `/effectiveinstruments reload` |
| Durability & repair | `data/<ns>/effectiveinstruments/aura/durability/<file>.json` | `config/effective_instruments/instrument_durability.json` | World load, `/reload`, `/effectiveinstruments reload` |
| Instrument item tag | `data/effectiveinstruments/tags/items/instruments.json` (`1.20.1`) / `tags/item/` (`1.21.1+`, also `effective_instruments:`) | — | World load, `/reload` |
| Entity type tags | `data/effective_instruments/tags/entity_types/<tag>.json` (`1.20.1`) / `tags/entity_type/` (`1.21.1+`, also `effectiveinstruments:`) | — | World load, `/reload` |
| Entity classification | — | `config/effective_instruments/entity_classification.json` | World load, `/effectiveinstruments reload` |

---

## Aura preset schema (v3)

File path: `data/<namespace>/effectiveinstruments/aura/presets/<id>.json` (filename stem `<id>` must match `[a-z0-9_]+`, max `64` chars; max file size `64 KB`). Schema version supports `1`, `2`, and `3` (`3` is current; files declaring `> 3` are skipped).

A preset must define **either** a non-empty `effects` array **or** a schema-3 `action` object — never both.

| Field | Type | Default | Description |
|---|---|---|---|
| `schemaVersion` | int | `1` | `1`, `2`, or `3` (files `> 3` are skipped) |
| `displayName` | string or Component JSON | `<id>` | UI button title |
| `description` | string or Component JSON | `""` | Tooltip description |
| `color` | string | `"FFFFFF"` | 6-char hex RGB color (no `#` or `0x`) for particles and highlight tint |
| `enabled` | boolean | `true` | `false` disables the preset everywhere |
| `durationTicks` | int | `160` | Legacy effect duration (`20–6000` clamped). For spell actions, sets NPC performance reference only |
| `radius` | int | `-1` | Range in blocks (`1–64` clamped), or `-1` for server/tier default. Spells only shrink, never exceed native area |
| `sortOrder` | int | `100` | Selector display order (lowest left-most) |
| `tiers` | string[] | `["stationary"]` | `"stationary"` and/or `"mobile"` |
| `polarity` | string | `"positive"` | `"positive"` (`support`/`buff`) or `"negative"` (`offensive`/`debuff`) |
| `showInSelector` | boolean | `true` if stationary | Whether shown in stationary selector |
| `provider` | string | `"auto"` | `"auto"`, `"legacy"`, or `"irons_spells"` (opts customized shipped presets into catalog spells) |
| `effects` | array | — | `[{"effect": "<ns>:<id>", "amplifier": 0..4}]` (`0` = Level I) |
| `action` | object | — | Schema 3 spell action (`{"type": "irons_spell", "spell": "...", "spellLevel": 1..100, "placement": "PERFORMER"\|"PERFORMER_GROUND", "minimumIntervalTicks": 0..72000}`) |
| `icon`, `iconSelected` | string | *(letter fallback)* | Optional texture `ResourceLocation` (replaced shipped presets show Iron's spell icon unless custom icon is set) |

### Copy-pasteable example: Legacy potion preset (`fire_ward.json`)

```json
{
  "schemaVersion": 2,
  "displayName": "Fire Ward",
  "description": "Grants Fire Resistance and Strength to nearby allies.",
  "color": "FF5500",
  "enabled": true,
  "durationTicks": 200,
  "radius": 16,
  "sortOrder": 50,
  "tiers": ["stationary"],
  "polarity": "positive",
  "showInSelector": true,
  "effects": [
    { "effect": "minecraft:fire_resistance", "amplifier": 0 },
    { "effect": "minecraft:strength", "amplifier": 0 }
  ]
}
```

### Copy-pasteable example: Iron's Spells preset (`sanctuary_song.json`)

Only the eight reviewed spells (`irons_spellbooks:healing_circle`, `fortify`, `cleanse`, `frostwave`, `heat_surge`, `shockwave`, `earthquake`, `poison_splash`) can run; `polarity` and `placement` (`PERFORMER_GROUND` for Healing Circle, Earthquake, Poison Splash; `PERFORMER` for the other five) must match the spell's adapter.

```json
{
  "schemaVersion": 3,
  "displayName": "Sanctuary Song",
  "description": "Places a Healing Circle around the musician.",
  "color": "E9C979",
  "enabled": true,
  "radius": -1,
  "sortOrder": 55,
  "tiers": ["stationary"],
  "polarity": "positive",
  "showInSelector": true,
  "action": {
    "type": "irons_spell",
    "spell": "irons_spellbooks:healing_circle",
    "spellLevel": 1,
    "placement": "PERFORMER_GROUND",
    "minimumIntervalTicks": 100
  }
}
```

*(JSON Schema Draft-07 reference: [aura.schema.json](schemas/aura.schema.json))*

---

## Instrument mapping schema (v2 / v3 — 1.8.0 Melodic Aura Invocation)

File paths:
- Stationary: `data/<namespace>/effectiveinstruments/aura/instrument_map/<file>.json`
- Mobile: `data/<namespace>/effectiveinstruments/aura/mobile_instrument_map/<file>.json`

Supports `schemaVersion` `1`, `2`, and `3` (`3` is current in `1.8.0`; files declaring `> 3` are ignored, and untouched `v1`/`v2` files keep exact `LEGACY_ACTIVITY` behavior without modification). Keys starting with `_` are treated as comments. Each entry maps an item `ResourceLocation` to either a string shorthand (`"aura_id"`) or an object:

| Row field | Type | Default | Description |
|---|---|---|---|
| `default` | string | *(optional)* | Default aura ID when the player selects `Default` (`D`) |
| `allowed` | string[] | `[default]` | Enabled same-tier aura IDs selectable on this instrument (`default` is always retained) |
| `activationPolicy` | string | *(inherits `melodicInvocation.defaultActivationPolicy`, `LEGACY_ACTIVITY`)* | `LEGACY_ACTIVITY` (1.7.x sliding-window notes/pulses), `SELECTED_PATTERN` (player picks aura, then plays its pattern), or `PATTERN_SELECTS_AURA` (matched pattern selects and authorizes one of `allowed`) |
| `unverifiedFallback` | string | *(inherits `REQUIRE_MANUAL_VERIFIED`)* | `REQUIRE_MANUAL_VERIFIED` (withholds aura/spell on activity-only paths such as IM autoplay while keeping native audio) or `LEGACY_FALLBACK` (explicitly permits 1.7.x activity activation on unverified paths) |
| `hintVisibility` | string | *(inherits `FULL`)* | `FULL` (shows tokens + key hints + progress), `PROGRESS_ONLY` (shows matched/expected step count only), or `HIDDEN` (hides sequence hints from selector/guide UI; note: patterns synced for client UI are not cryptographically secret from modified clients) |
| `latchScope` | string | `"SESSION"` | `SESSION` (once matched, ordinary notes sustain the session until silence/close/swap) or `PER_INVOCATION` (re-requires the pattern per legacy pulse or per committed Iron's spell) |
| `noteDomain` | string | *(auto-resolved)* | Canonical note domain for custom/API instruments (`grid_3x7`, `grid_2x7`, `drum_djem_2x4`, `drum_glorious`, `grid_noteblock_3x8`, `midi_chromatic`, `custom`). Known GI, EMI, and IM instruments enforce their hardware domain automatically and reject conflicting values |
| `patterns` | object | `{}` | Map of `<allowed_aura_id>` → either a shorthand token array `["TOKEN1", ...]` (`2..12` canonical tokens), `{"mode": "FIXED", "notes": [...]}`, or `{"mode": "GENERATED", "length" \| "minLength"/"maxLength": 2..12, "alphabet": [...]}` (up to `16` patterns per instrument; custom `alphabet` accepts `1..64` validated domain tokens) |
| `generatePatterns` | boolean or object | *(auto when `patterns` empty & pattern policy active)* | Deterministic world-seeded pattern generation for allowed auras lacking an explicit entry in `patterns`. Accepts `true`, `false`, or `{"enabled": true, "length": 5}` (`"minLength"`/`"maxLength"` within `2..12`, optional `"alphabet"` of `1..64` validated domain tokens). When a row requires patterns and omits both `patterns` and `generatePatterns`, EI automatically generates sequences of `melodicInvocation.defaultGeneratedLength` (`5`) |

**Validation & recognition rules (`MappingAssembler`, `PatternGenerator`, `OrderPatternMatcher`):**
- Disabled, missing, wrong-tier, or disallowed target auras never become invokeable via `patterns`.
- Under `SELECTED_PATTERN` or `PATTERN_SELECTS_AURA`, if you declare any explicit `patterns`, every remaining allowed aura must either have its own `patterns` entry or opt into `generatePatterns` (omitting both `patterns` and `generatePatterns` auto-generates for all allowed auras using `melodicInvocation.defaultGeneratedLength`).
- Fixed and generated patterns on the same instrument must be **duplicate-free** and **prefix-free** (no pattern may be a prefix of another pattern on that instrument, so recognition depends strictly on note order rather than timing or disambiguation timeouts). Malformed rows log a clear problem and preserve the lower layer's valid row.
- Generated sequences derive via SHA-256 from `<world>/effectiveinstruments/pattern_seed.json` (`WorldPatternSeed`, algorithm v1 — independent of the Minecraft worldgen seed and never sent over the network), `(tier, instrumentId, auraId)`, and the instrument's canonical `NoteDomain`, remaining identical across restarts, reloads, and JSON key reordering until an operator runs `/effectiveinstruments mapping seed reroll` or `seed set <value>`.
- During live play, `OrderPatternMatcher` retains the longest valid prefix (KMP) on mistyped notes in `SELECTED_PATTERN` mode, restarts at a single note (`length <= 1`) on mismatches in `PATTERN_SELECTS_AURA` mode so a failed attempt cannot accidentally complete another aura, ignores duplicate identical notes on the same server tick, and clears partial progress if two distinct notes arrive on the exact same tick (unordered chord).

### Canonical note domains (`noteDomain`)

| Domain ID (`noteDomain`) | Instruments | Valid canonical tokens & accepted aliases | Default generator alphabet |
|---|---|---|---|
| `grid_3x7` | GI 3×7 instruments (Windsong/Vintage Lyre, Floral Zither, Ukulele) & EMI 21-note instruments (Guitar, Keyboard, Keyboard Stand, Koto, Pipa, Saxophone, Shamisen, Trombone, Violin) | `L1`..`L7`, `M1`..`M7`, `H1`..`H7` (low/mid/high diatonic rows; aliases `C3`..`B3`, `C4`..`B4`, `C5`..`B5` normalized) | All `21` tokens (`L1`..`H7`) |
| `grid_2x7` | GI Nightwind Horn (`2×7` held-note grid) | `L1`..`L7`, `H1`..`H7` (aliases `C3`..`B3`, `C4`..`B4` normalized) | All `14` tokens (`L1`..`L7`, `H1`..`H7`) |
| `drum_djem_2x4` | GI Djem Djem Drum (`2×4` percussion pad) | `D1`..`D8` | All `8` tokens (`D1`..`D8`) |
| `drum_glorious` | GI Arataki's Great and Glorious Drum (`2`-voice taiko) | `DON`, `KA` (aliases `D1`/`LEFT` → `DON`, `D2`/`RIGHT` → `KA`) | `DON`, `KA` |
| `grid_noteblock_3x8` | All 16 EMI `*_note_block_instrument` items (`pitch` `-12..+12`, MIDI `54..78`) | `F#3`, `G3`, `G#3`, `A3`, `A#3`, `B3`, `C4`, `C#4`, `D4`, `D#4`, `E4`, `F4`, `F#4`, `G4`, `G#4`, `A4`, `A#4`, `B4`, `C5`, `C#5`, `D5`, `D#5`, `E5`, `F5`, `F#5` (flat aliases `DB`..`BB` and `N0`..`N24` normalized) | Natural notes in `-12..+11` (`G3`..`F5`) |
| `midi_chromatic` | Immersive Melodies instruments & unknown mobile-tier instruments (MIDI `0..127`, `60` = `C4`) | `C-1`..`G9` using `#` sharps (e.g. `C4`, `C#4`, `D4`; flat aliases `DB`..`BB` and `MIDI_0`..`MIDI_127` normalized) | IM's 8 home-row natural keys: `C4`, `D4`, `E4`, `F4`, `G4`, `A4`, `B4`, `C5` |
| `custom` | Unknown stationary third-party instruments integrating via `EffectiveInstrumentsAPI` | Any `[A-Z0-9_#-]{1,16}` token (MIDI flat aliases normalized to `#`) | `C4`, `D4`, `E4`, `F4`, `G4`, `A4`, `B4`, `C5` |

### Example: Fixed non-referential patterns & deterministic world-seeded generation (v3)

```json
{
  "schemaVersion": 3,
  "_comment": "Opt-in melodic invocation examples using original abstract token sequences",
  "genshinstrument:windsong_lyre": {
    "default": "zephyrs_blessing",
    "allowed": ["zephyrs_blessing", "zephyrs_wrath"],
    "activationPolicy": "PATTERN_SELECTS_AURA",
    "unverifiedFallback": "REQUIRE_MANUAL_VERIFIED",
    "hintVisibility": "FULL",
    "latchScope": "SESSION",
    "patterns": {
      "zephyrs_blessing": ["L1", "M2", "H3", "M2", "L5"],
      "zephyrs_wrath": ["H7", "M5", "L3", "M4", "L1"]
    }
  },
  "evenmoreinstruments:koto": {
    "default": "tranquil_current",
    "allowed": ["tranquil_current", "fathomless_pull"],
    "activationPolicy": "SELECTED_PATTERN",
    "hintVisibility": "PROGRESS_ONLY",
    "generatePatterns": {
      "enabled": true,
      "length": 5
    }
  },
  "myinstrumentmod:wooden_ocarina": "fire_ward"
}
```

*(JSON Schema Draft-07 reference: [instrument_auras.schema.json](schemas/instrument_auras.schema.json))*

---

## Durability schema (v1)

File path: `data/<namespace>/effectiveinstruments/aura/durability/<file>.json` (or `config/effective_instruments/instrument_durability.json`).

- `maxDurability`: integer `1..1000000` (omitting uses `durability.defaultMax`).
- `repairMaterial`: item `ResourceLocation`, or `""` to disable material repair.
- `repairPerUnit`: integer `1..maxDurability` (omitting defaults to `maxDurability / 5`).

```json
{
  "schemaVersion": 1,
  "instruments": {
    "myinstrumentmod:wooden_ocarina": {
      "maxDurability": 1000,
      "repairMaterial": "minecraft:oak_planks",
      "repairPerUnit": 200
    }
  }
}
```

---

## Entity-type tags, item tag, and classification

### Item tag (`#effectiveinstruments:instruments`)

Add custom playable instruments without creating a mapping row by tagging them under `data/effectiveinstruments/tags/items/instruments.json` on `1.20.1` Forge (or `tags/item/instruments.json` on `1.21.1+` NeoForge; the `effective_instruments:` namespace is also read). Tagged items gain `durability.defaultMax` tracking and offer all enabled tier-matching selector auras.

```json
{
  "replace": false,
  "values": [
    "myinstrumentmod:wooden_ocarina"
  ]
}
```

### Entity-type tags

Shipped empty under `data/effective_instruments/tags/entity_types/` on `1.20.1` Forge (and `tags/entity_type/` on `1.21.1+` NeoForge; both `effective_instruments:` and `effectiveinstruments:` namespaces are honored):

| Tag | Effect |
|---|---|
| `ignore` | Excluded from **both** positive and offensive auras and spells (highest priority) |
| `always_buff` | Treated as `OWN_PET` (always buffed by positive auras, spared by offensive) |
| `always_debuff` | Treated as `HOSTILE_MOB` |
| `treat_as_villager` | Treated as `VILLAGER` |
| `treat_as_iron_golem` | Treated as `IRON_GOLEM` |
| `force_performer` | Any tagged `Mob` holding a playable instrument in either hand can perform |
| `never_performer` | Blocks the entity type from performing across all adapters and tags |
| `player_proxy_owner` | Stand-in for its owning player (requires resolved owner; counts toward owner cap; `OWN_PET` for owner, `OTHER_PLAYER` for others) |
| `enemy_bard` | Hostile musician when `npcs.enemyBards = true` (buffs `Enemy` mobs, debuffs players/villagers/golems, plays beyond `8` blocks) |

Example (`data/effective_instruments/tags/entity_types/ignore.json`):

```json
{
  "replace": false,
  "values": [
    "minecraft:armor_stand",
    "dummmmmmy:target_dummy"
  ]
}
```

### Entity classification JSON (`entity_classification.json`)

`config/effective_instruments/entity_classification.json` supports `category` values: `OWN_PET`, `OTHER_PLAYER`, `OTHER_PLAYER_PET`, `VILLAGER`, `IRON_GOLEM`, `PASSIVE_MOB`, `HOSTILE_MOB` (`MUSICIAN` is rejected if specified). `requireTamed: true` restricts `OWN_PET` matching to tamed `TamableAnimal` / `AbstractHorse` instances belonging to the performer (`delegateTo` is reserved and not executed).

```json
{
  "alexsmobs:gorilla": { "category": "OWN_PET", "requireTamed": true },
  "cataclysm:ignis": { "category": "HOSTILE_MOB" }
}
```

**Classification precedence:** `ignore` tag → adapter hint (`enemy_bard`, etc.) → `player_proxy_owner` / `always_*` / `treat_as_*` tags → `entity_classification.json` → owner providers & scoreboard teams & faction → vanilla entity bucket.

---

## Third-party mod API

Mods wanting native Effective Instruments support without depending on Genshin Instruments can call `com.crims.effectiveinstruments.api.EffectiveInstrumentsAPI` (server thread only) and listen to `com.crims.effectiveinstruments.api.event.PerformanceSpellCastEvent` (posted cancelably before non-player spell commits):

- **Verified note-identity pipeline (`1.8.0+`, recommended for Melodic Aura Invocation):**
  `EffectiveInstrumentsAPI.notifyInstrumentOpen(player, instrumentId, hand)` →
  `EffectiveInstrumentsAPI.notifyNotePlayed(player, VerifiedNoteContext.held(instrumentId, hand, canonicalNote))` (or `VerifiedNoteContext.placed(instrumentId, blockPos, canonicalNote)`) →
  `EffectiveInstrumentsAPI.notifyInstrumentClose(player)`.
  - `RELEASE` phases never advance patterns or consume durability.
  - Non-player performers with verified note tokens can call `EffectiveInstrumentsAPI.notifyNpcNotePlayed(entity, instrumentStack, VerifiedNoteContext.held(instrumentId, hand, canonicalNote))` (satisfies `melodicInvocation.npcPatternPolicy = "REQUIRE_VERIFIED_EMITTER"`).
  - Query runtime backend capability tiers with `EffectiveInstrumentsAPI.getStationaryNoteCapability()`, `EffectiveInstrumentsAPI.getMobileManualNoteCapability()`, and `EffectiveInstrumentsAPI.getMobileAutoplayNoteCapability()`.
  - **Version type note:** `EffectiveInstrumentsAPI` uses `net.minecraft.resources.ResourceLocation` on Forge `1.20.1` and NeoForge `1.21.1`, and `net.minecraft.resources.Identifier` on NeoForge `26.1.2`.
- **Legacy activity-only note pipeline (`1.7.0+`, binary- and source-compatible):** `EffectiveInstrumentsAPI.notifyNotePlayed(player, NoteContext.held(instrumentId, hand))` (and `notifyNotePlayed(player)`). Treated as `ACTIVITY_ONLY`: works identically under `LEGACY_ACTIVITY`, and follows `unverifiedFallback` (`REQUIRE_MANUAL_VERIFIED` vs `LEGACY_FALLBACK`) when an instrument requires a melodic pattern.
- **Mobile state inspection:** `EffectiveInstrumentsAPI.isImmersiveMelodiesCompatActive()` and `EffectiveInstrumentsAPI.getMobileState(player)`.

---

## Upgrading and removing Effective Instruments

- **Pre-`1.2` config migration:** If old `config/effectiveinstruments-*.toml` files exist, EI logs a warning to move settings to `<world>/serverconfig/effective_instruments/server.toml` (or `defaultconfigs/effective_instruments/server.toml`) and `config/effective_instruments/client.toml`.
- **`1.6.x` → `1.7.x` → `1.8.0` upgrade:** Network protocol is **`7`** in `1.8.0` (up from `6` in `1.7.0`–`1.7.2` and `4`/`5` in `1.6.x`). World saves, operator mapping overrides (`mapping_overrides.json`), spell cooldown ledgers, companion bard settings, and saved player/NPC selections (`effectiveinstruments_mobile_selections.dat`) migrate seamlessly without data loss, and untouched configs remain on `LEGACY_ACTIVITY` by default.
- **Uninstalling Effective Instruments:** Safe on existing worlds — EI adds no worldgen, blocks, items, or entities. Stored `EIDurability` NBT tags (`1.20.1` Forge) or `effectiveinstruments:durability` Data Components (`1.21.1` / `26.1.2` NeoForge, with transparent `CUSTOM_DATA` `"EIDurability"` migration on read) remain inert on foreign instrument stacks if the mod is removed. *(Removing Iron's Spells 'n Spellbooks from an existing world is governed by Iron's `pocket_dimension`, not EI.)*
