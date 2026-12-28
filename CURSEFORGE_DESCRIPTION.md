# Effective Instruments

**Play music. Empower allies. Or curse your enemies.** Effective Instruments adds a magical aura system to your favorite instrument mod, letting musicians grant potion effects to nearby players and tamed pets while they perform — or, if they pick the negative-polarity variant, inflict debuffs on nearby mobs. Every instrument has its own unique positive *and* offensive aura — pick up a Windsong Lyre and feel the breeze quicken your step (positive) or call down a howling gale that slows and weakens every foe in range (offensive).

**New in 1.8.0 — Melodic Aura Invocation & NPC Safety!** Optional **order-based note-sequence invocation** across **Forge `1.20.1`**, **NeoForge `1.21.1`**, and **NeoForge `26.1.2`** (network protocol **7**; default `1.7.x` pick-an-aura-and-play gameplay stays unchanged!). Modpack authors and server admins can opt instruments into **`SELECTED_PATTERN`** or **`PATTERN_SELECTS_AURA`** (multiple spells/auras selectable on one instrument by playing different `2–12` note patterns — **order, not rhythm**, with fixed or deterministic world-seeded generated sequences, accessible `◆`/`◇` step markers, memorization modes, and `/effectiveinstruments aura guide`). Also includes Brain-driven **Touhou Little Maid** Immersive Melodies support, IM key-release filtering, temporary display-prop filtering (`townstead:prop`, `mca:temporary`, `mca_suite:temporary_prop`), MCA Reborn restraint/detention (**MCA: Crime**) & hostile/zombie villager guards, and canceled-death protection. *(On NeoForge `26.1.2`, Immersive Melodies `0.8.6` is supported in a clean unbundled build; GI, EMI, and Iron's Spells have no upstream `26.1.2` releases yet.)*

**Previously in 1.7.1 — Multi-Loader Parity & Latest Dependency Compatibility:** Available on **Forge `1.20.1`**, **NeoForge `1.21.1`**, and **NeoForge `26.1.2`**. Updated for **Genshin Instruments `5.2` + Architectury** (retaining `5.0` on `1.20.1` and `5.1` on `1.21.1`), **Even More Instruments `6.2`** (`keyboard_stand` normalization & wear-free bows/records/loopers), **Immersive Melodies `0.8.6`**, **Iron's Spells 'n Spellbooks `3.16.4`** (backward-compatible with `3.16.3` on `1.20.1` & `1.21.1`), and **MCA Reborn `7.7+`/`8.2.1`**.

**From 1.7.0:** The datapack loader and GitHub NPC work are merged: datapack-driven auras that any pack can change, first-use fixes (your first aura choice and first note always work), Default / Off (practice) / any allowed aura per instrument, a keyboard-accessible selector with a status line, fair effect overlap between musicians, NPC bards that keep playing audibly, owner controls for companion bards, optional enemy bards and duets, and an in-game mapping editor for operators. Network protocol is **7** in `1.8.0` — client and server must both run `1.8.0` on the same Minecraft/loader target (`1.7.x` worlds and configs upgrade seamlessly).

**Also included (1.7.0+) — Iron's Spells 'n Spellbooks spells!**
- **Your music casts real Iron's spells.** Install [Iron's Spells 'n Spellbooks](https://www.curseforge.com/minecraft/mc-mods/irons-spells-n-spellbooks) (tested: `1.20.1-3.16.4`, `1.21.1-3.16.4`, and `3.16.3`) and every built-in aura becomes a native spell, with Iron's own visuals and effects:
  - **Support:** Healing Circle, Fortify, Cleanse.
  - **Offense:** Frostwave, Heat Surge, Shockwave, Earthquake, Poison Splash.

  All 42 instruments and 84 auras are mapped.
- **Aimed by Effective Instruments.** Offensive spells never hit you, your pets, your allies or your teammates, nor other players while PvP is off. Entities in the `ignore` tag are neither buffed nor attacked. Lingering clouds and fields keep checking on every tick.
- **Paced by the performance.** A short warmup, then one cast per interval, sharing the spell's cooldown with your spellbook. Note spam, chords, reopening the instrument, relogging or reloading can't speed it up.
- **Nothing is rewritten.** Your edited presets, disabled auras, custom auras and mappings are kept as authored. Remove Iron's, or set `providerMode = "LEGACY"`, and the classic potion auras return.
- **Custom spell auras.** Aura JSON schema 3 adds an `action` block, so a preset can cast any of the eight curated spells.
- **Safe on other releases.** Other Iron's versions are detected before anything is changed, and Effective Instruments keeps its classic auras.
- **Clear feedback.** Tooltips, a status line and `/effectiveinstruments spells` show which spell an aura casts, its cooldown and why it isn't firing.

**New in 1.6.0 — Multi-mod NPC compatibility!**
- **Hand an instrument to an NPC and they'll play it.** Nine NPC mods now ship as fully-supported aura performers: Recruits, Guard Villagers, Easy NPC (BOs), Doggy Talents Next, Iron's Spells summons, Ars Nouveau Starbuncle, Touhou Little Maid, MCA Reborn villagers, and Pehkui (library hook). Equip an NPC with an instrument and they swing their mainhand, emit aura-note particles, and apply the instrument's default aura — same mechanic as a player, fully autonomous.
- **MCA Reborn full integration.** Your married MCA villager is classified as `OWN_PET` of the spouse for positive-aura targeting *and* can play instruments herself.
- **`/effectiveinstruments npcs` diagnostic tree:** `adapters` lists every loaded NPC adapter and capabilities; `list [radius] [all]` enumerates nearby NPCs (with `[target]` tag for Tier-2/3 target-only entities); `diagnose <entity>` dumps the full performer state for one entity.
- **Auto-aura selection for NPCs.** NPCs have no UI to pick an aura — they automatically use their held instrument's default mapping. Hand a different instrument, the aura changes.
- **Mobile-tier NPC support.** Immersive Melodies instruments work on NPCs too — a maid with an IM violin emits mobile-tier auras at every pulse.
- **Tag- and JSON-driven extensibility.** Modpack authors can override any entity's friend/foe classification via data tags (`effective_instruments:always_buff`, `:always_debuff`, `:ignore`, etc.) or `entity_classification.json` — no Java code needed for long-tail mods. Twenty-one curated defaults ship for Alex's Mobs, Friends & Foes, Twilight Forest, Cataclysm, Mowzie's Mobs, and more.
- **Pehkui scale-aware aura radius.** Non-player performers' aura radius multiplies by their Pehkui BASE scale — a scaled-up giant maid casts a bigger aura.
- **Performance bounds.** Per-chunk / per-owner / per-server NPC performer caps prevent armies from melting the TPS.
- **Player path byte-identical to 1.5.0.** Vanilla worlds with EI + GI + IM see no behavioral difference — gated by the new `AuraBehaviorParityTest`.

**New in 1.5.0:**
- **Genshin Instruments is now optional!** Effective Instruments works with [Genshin Instruments](https://www.curseforge.com/minecraft/mc-mods/genshin-instruments) (stationary screen-based instruments), [Immersive Melodies](https://www.curseforge.com/minecraft/mc-mods/immersive-melodies) (mobile passive instruments), or both. Pick whichever backend you prefer — the mod adapts.
- **Standalone Immersive Melodies mode** — install just IM and Effective Instruments, no GI required, and the mobile aura tier works as expected.
- **`/effectiveinstruments diagnose`** now reports backend availability up-front, so admins can verify which backends are detected without reading logs.
- **Dependency quarantine** — GI's class loading is fully isolated behind a compat layer. No `NoClassDefFoundError` when GI is missing.

**New in 1.4.x:**
- **Offensive (negative) auras** — every instrument gets a mirrored debuff variant (Wither, Poison, Slowness, Blindness, etc.). Pick the red-bordered icon to swap polarities on the fly.
- **Instrument durability** — instruments now wear out with use (per-instrument NBT durability) and can be repaired on an anvil. Vanilla-style durability bar under every instrument slot. Offensive auras wear instruments out faster.
- **1-to-1 unique auras across 42 instruments.** Every GI, EMI (including all 16 note-block variants), and Immersive Melodies instrument has its own distinct positive + offensive pair — 84 unique auras shipped.
- **Broad offensive targeting by default** — negative auras hit every mob in range except the musician, their own pets, and other players' pets. Admins can flip to fine-grained per-category control if preferred.
- **Diagnostics command** — `/effectiveinstruments diagnose` surfaces every gate in the aura pipeline so "why isn't my aura firing?" has a one-command answer.

**From 1.3.0:** Optional [Immersive Melodies](https://www.curseforge.com/minecraft/mc-mods/immersive-melodies) support! Walk around playing an IM instrument and receive lighter, passive buffs — no screen needed.

---

## How It Works

### Stationary Tier (Genshin Instruments / Even More Instruments)

1. **Open any instrument** from Genshin Instruments (or Even More Instruments).
2. **Your instrument's default positive aura auto-selects.** Each instrument has a default aura mapped to it — no manual selection needed.
3. **Play a single note and the aura applies immediately** to all valid targets in range. Effects refresh as you keep playing; colored music note particles float outward to show the aura's reach.
4. **Pick the red-bordered icon** in the top-right to switch to the instrument's offensive variant. Non-ambient particles on affected mobs show the debuff landed.
5. **Stop playing** and the aura deactivates after a short grace window (configurable, default 5 seconds). Effects naturally expire.
6. **Close the instrument** and the aura clears. Open the same instrument again and it restores your saved selection for that instrument in this world.

### Mobile Tier (Immersive Melodies — optional)

When [Immersive Melodies](https://www.curseforge.com/minecraft/mc-mods/immersive-melodies) is installed alongside Effective Instruments:

1. **Hold an IM instrument** and start a melody (autoplay) or use free-play mode.
2. **Walk around freely** — a passive aura buff applies to you and nearby allies every pulse (default: once per second). Colored music notes float around the musician while the aura is active.
3. **Pause or switch instruments** — effects linger briefly then clear.
4. **Pick the red-bordered icon** to swap to the mobile-tier offensive aura for the held instrument.

Mobile auras are deliberately lighter than stationary ones (mostly a single Level-I effect, shorter range and duration) for balance. Every one of the 84 auras has its own effect combination. If both tiers would apply to the same player, the stationary tier takes precedence by default.

> **Free play** activates the aura from the notes you actually play (no autoplay required). Browsing the melody list does nothing and costs no durability.

---

## Instrument Auras

Every instrument ships with its own unique, thematic aura:

### Genshin Instruments

| Instrument | Aura | Effects |
|---|---|---|
| **Windsong Lyre** | Zephyr's Blessing | Speed I |
| **Vintage Lyre** | Echoes of Antiquity | Regeneration I |
| **Floral Zither** | Bloom Veil | Absorption I + Saturation I |
| **Glorious Drum** | Warcry Cadence | Strength I + Resistance I |
| **Nightwind Horn** | Moonlit Passage | Night Vision + Slow Falling |
| **Ukulele** | Sunkissed Serenade | Luck I |
| **Djem Djem Drum** | Rhythm of the Earth | Haste I + Jump Boost I |

### Even More Instruments

| Instrument | Aura | Effects |
|---|---|---|
| **Guitar** | Wanderer's Anthem | Speed I + Jump Boost I |
| **Keyboard** | Harmonic Resonance | Regeneration I + Haste I |
| **Koto** | Tranquil Current | Water Breathing + Dolphin's Grace |
| **Pipa** | Silk Road Vigor | Speed I + Strength I |
| **Saxophone** | Smoky Allure | Hero of the Village I |
| **Shamisen** | Ghost Flame | Fire Resistance + Strength I |
| **Trombone** | Bulwark Fanfare | Resistance I + Absorption II |
| **Violin** | Heartstring Aria | Regeneration I + Absorption I |

Note Block Instrument variants (basedrum, bass, bell, etc.) are also mapped to thematically matching auras — use `/effectiveinstruments mapping inspect stationary <instrument>` in game, or `/effectiveinstruments mapping export stationary` for the full list.

### Immersive Melodies (mobile passive tier)

| IM Instrument | Passive Aura | Effect | Offensive Aura | Effect |
|---|---|---|---|---|
| **Flute** | Windstep | Speed I + Dolphin's Grace | Gale Shock | Slowness I |
| **Lute** | Traveler's Hum | Luck I + Jump Boost I | Calamity's Chant | Poison I |
| **Piano** | Measured Tempo | Haste I | Iron Hammer | Weakness I |
| **Vielle** | Hearthsong | Regeneration I + Fire Resistance | Winter's Chill | Slowness I + Mining Fatigue I |
| **Didgeridoo** | Earthpulse | Jump Boost I | Stone Ward | Mining Fatigue I |
| **Bagpipe** | Steadfast Drone | Resistance I | Battle March | Weakness I + Nausea |
| **Trumpet** | Brass Call | Strength I | War Cry | Weakness I + Glowing |
| **Tiny Drum** | March Tap | Speed I + Haste I | War Drum | Slowness I + Glowing |
| **Triangle** | Clear Ping | Night Vision | Echoing Chill | Blindness |
| **Handpan** | Stillwater | Water Breathing | Abyssal Rattle | Nausea II |
| **Ender Bass** | Shade Resonance | Fire Resistance | Soul Tremor | Wither I + Darkness |

All auras can be freely customized, disabled, or deleted. Add your own by creating new JSON files.

---

## Fully Data-Driven Aura System

Every aura is defined by a simple JSON file. The 84 shipped auras (31 stationary positive + 31 stationary offensive + 11 mobile positive + 11 mobile offensive), the instrument mappings and durability ship as datapack data inside the mod:

```
data/<namespace>/effectiveinstruments/aura/presets/<id>.json
```

Any datapack can replace or add them. For quick server-side tweaks you can also drop files into `config/effective_instruments/auras/` (an override layer, on by default; nothing is generated there). From there, you have full control:

- **Edit** any shipped aura by placing a replacement JSON in a datapack or `config/effective_instruments/auras/` — change its effects, duration, radius, color, name, or description
- **Disable** an aura by setting `"enabled": false` — it won't appear in-game
- **Create new auras** by adding your own `.json` files to a datapack or override folder

### Aura JSON Format

```json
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
```

**New in 1.3.0:** Two optional fields control tier support:
- `"tiers"` — array of `"stationary"`, `"mobile"`, or both. Defaults to `["stationary"]` if omitted, so existing files need no edits.
- `"showInSelector"` — `true`/`false`. Defaults to `true` for stationary presets, `false` for mobile-only.

**Fields:**

| Field | Type | Description |
|---|---|---|
| `displayName` | string | Name shown on the button tooltip |
| `description` | string | Tooltip description line |
| `color` | string | Hex color code (e.g. `"FF8800"`) — used for particles and UI highlights |
| `enabled` | bool | Whether this aura appears in the selector |
| `durationTicks` | int | How long applied effects last (20 ticks = 1 second) |
| `radius` | int | Aura range in blocks. Use `-1` to inherit the global server default |
| `sortOrder` | int | Button ordering in the UI (lower = further left) |
| `effects` | array | List of potion effects to apply (see below) |
| `tiers` | array | *(Optional)* Which tiers: `["stationary"]`, `["mobile"]`, or both |
| `showInSelector` | bool | *(Optional)* Show in stationary selector UI |
| `icon` | string | *(Optional)* Resource location for the button icon texture |
| `iconSelected` | string | *(Optional)* Resource location for the selected icon texture |

Each entry in the `effects` array takes:
- `"effect"` — the registry name of the potion effect (e.g. `"minecraft:regeneration"`, `"minecraft:speed"`)
- `"amplifier"` — effect level minus 1 (0 = Level I, 1 = Level II, etc.)

If `icon`/`iconSelected` are omitted, the button displays the first letter of the display name as a fallback — so custom auras don't require any texture work.

**New in 1.7.0 (schema 3):** with Iron's Spells 'n Spellbooks installed, a preset can cast a native spell instead of applying effects:

```json
{
  "schemaVersion": 3,
  "displayName": "Sanctuary Song",
  "description": "Create a healing circle around the musician.",
  "polarity": "POSITIVE",
  "action": { "type": "irons_spell", "spell": "irons_spellbooks:healing_circle", "spellLevel": 1 }
}
```

A preset uses either `effects` or `action`, never both. The optional `"provider"` field (`"auto"`, `"legacy"`, `"irons_spells"`) overrides automatic spell replacement for that preset.

---

## Instrument-Aura Mapping (Schema v2 / v3)

Instrument mappings ship as datapack data under `data/effectiveinstruments/effectiveinstruments/aura/instrument_map/` (stationary) and `mobile_instrument_map/` (mobile), and can be overridden by custom datapacks, optional config overrides (`config/effective_instruments/instrument_auras.json` / `mobile_instrument_auras.json`), or in-game operator edits (`/effectiveinstruments mapping ...`).

**Two formats are supported per entry (for both stationary and mobile tiers):**

**String shorthand** — single aura, default and only option:
```json
"genshinstrument:windsong_lyre": "zephyrs_blessing"
```

**Object form** — default aura, allowed list, and optional `1.8.0` melodic pattern rules (`schemaVersion: 3`):
```json
{
  "schemaVersion": 3,
  "genshinstrument:windsong_lyre": {
    "default": "zephyrs_blessing",
    "allowed": ["zephyrs_blessing", "zephyrs_wrath"],
    "activationPolicy": "PATTERN_SELECTS_AURA",
    "hintVisibility": "FULL",
    "patterns": {
      "zephyrs_blessing": ["L1", "M2", "H3", "M2", "L5"],
      "zephyrs_wrath": ["H7", "M5", "L3", "M4", "L1"]
    }
  }
}
```

- If an instrument is **not listed**, all enabled, selector-visible auras of its tier are shown (no default).
- The default aura is always included in the allowed list automatically.
- Use `/effectiveinstruments reload` or `/reload` to apply changes without restarting.

---

## Commands

| Command | Permission | Description |
|---|---|---|
| `/effectiveinstruments aura [default\|off\|<aura>\|guide]` | Everyone | View clickable aura choices, pick an aura, or view `1.8.0` melodic pattern hints |
| `/effectiveinstruments status [player]` | Everyone (other players: OP 2) | Show performance phase, activation policy, pattern progress, and stationary/mobile state |
| `/effectiveinstruments diagnose` | Everyone | Dump full pipeline state, backend capability matrix, targeting, durability, and spell diagnostics |
| `/effectiveinstruments spells [list [page]]` | Everyone | Iron's spell provider state and per-aura spell/legacy catalog resolution |
| `/effectiveinstruments npcs adapters \| list [radius] [all] \| diagnose <entity>` | Everyone | NPC adapter status, nearby NPC performers/targets, and per-entity diagnostics |
| `/effectiveinstruments bard <entity> [info\|mode automatic\|quiet\|play\|aura ...]` | Read: Everyone; Control: Owner or OP 2 | Inspect or control companion bards (also: `Sneak + Use` with an empty hand) |
| `/effectiveinstruments reload` | OP (level 2) | Strictly rebuild presets, mappings, durability, classification, and spell catalog |
| `/effectiveinstruments data` | OP (level 2) | Inspect data layers, counts, pattern seed fingerprint, and reload diagnostics |
| `/effectiveinstruments durability {get\|set <n>\|repair}` | OP (level 2) | Inspect or edit held instrument durability |
| `/effectiveinstruments mapping ...` | OP (level 2) | Inspect, edit (`default`, `allow`, `disallow`, `policy`, `fallback`, `hints`, `latch`, `pattern fixed\|generated\|auto\|clear`, `seed [show\|reroll\|set]`), preview, apply, undo, and export mappings |
| `/effectiveinstruments reset-mappings [stationary\|mobile] [preview\|confirm\|restore]` | OP (level 2) | Preview, back up and remove a config mapping override, or restore the latest backup |
| `/effectiveinstruments help` | Everyone | Print data paths and command summary |

---

## Configuration

- **Server config:** `<world>/serverconfig/effective_instruments/server.toml` (copy to `defaultconfigs/effective_instruments/server.toml` for modpack defaults across new worlds).
- **Client config:** `config/effective_instruments/client.toml`.
- **Optional JSON overrides:** `config/effective_instruments/` (`auras/*.json`, `instrument_auras.json`, `mobile_instrument_auras.json`, `instrument_durability.json`) layer over datapacks when `general.allowConfigOverrides = true`.

### Server Config (`<world>/serverconfig/effective_instruments/server.toml`)

**General (`[general]`):** `enabled` (`true`), `noteWindowTicks` (`100`), `auraTickIntervalTicks` (`10`), `defaultRadius` (`16`), `effectOverwritePolicy` (`REFRESH_TIES`), `noteThresholdMin` (`1`), `noteThresholdWindowTicks` (`40`), `allowConfigOverrides` (`true`), `allowOperatorMappingEdits` (`true`), `immediateApplyMinIntervalTicks` (`4`), `practiceModeWearsInstrument` (`true`), `debugMode` (`false`).

**Targeting (`[positiveTargeting]` & `[offensiveTargeting]`):**
- Positive auras always include yourself and your own pets/allies; other players (`true`), other players' pets (`true`), villagers (`true`), iron golems (`true`), passive mobs (`false`), hostile mobs (`false`), `maxTargetsPerTick` (`32`).
- Offensive auras always exclude yourself, your own pets, scoreboard teammates (friendly fire off), and other players/pets while PvP is off; `enabled` (`true`), `includeAllNonPets` (`true`), `preset` (`FROM_FLAGS` | `BROAD` | `HOSTILES_ONLY`), per-category fine-grained toggles, `maxTargetsPerTick` (`32`), `durabilityCostMultiplier` (`2`).

**Durability (`[durability]`):** `enabled` (`true`), `creativeImmunity` (`true`), `costPerNote` (`1`), `costPerMobilePulse` (`1`), `defaultMax` (`1200`), `anvilCombineBonusPercent` (`12`). Tracked via `EIDurability` NBT on Forge `1.20.1` and `effectiveinstruments:durability` Data Components on NeoForge `1.21.1` / `26.1.2`.

**Mobile tier (`[mobileTier]`):** No-ops when Immersive Melodies is absent (targeting inherits from `[positiveTargeting]` and `[offensiveTargeting]`): `enabled` (`true`), `pulseIntervalTicks` (`20`), `lingerTicks` (`60`), `defaultRadius` (`8`), `maxTargetsPerTick` (`16`), `suppressWhenStationaryActive` (`true`).

**Melodic Aura Invocation (`[melodicInvocation]`, new in `1.8.0`):** `defaultActivationPolicy` (`LEGACY_ACTIVITY` | `SELECTED_PATTERN` | `PATTERN_SELECTS_AURA`), `unverifiedBackendPolicy` (`REQUIRE_MANUAL_VERIFIED` | `LEGACY_FALLBACK`), `npcPatternPolicy` (`LEGACY_AUTOMATIC` | `REQUIRE_VERIFIED_EMITTER` | `QUIET_WHEN_REQUIRED`), `defaultHintVisibility` (`FULL` | `PROGRESS_ONLY` | `HIDDEN`), `patternInactivityResetTicks` (`200`), `defaultGeneratedLength` (`5`).

**Also configurable:** `[duets]`, `[ironsSpellbooks]` (provider mode, mana/instrument resource mode, shared cooldowns, warmup, field caps), and `[npcs]` + per-mod `[npcs.<modid>]` sections.

### Client Config (`config/effective_instruments/client.toml`)

| Setting | Default | Description |
|---|---|---|
| `overlay.showOverlay` | `true` | Show the aura selector buttons on instrument screens |
| `overlay.overlayScale` | `1.0` | Scale factor for overlay buttons (`0.5`–`2.0`) |
| `overlay.compactMode` | `false` | Use a compact button layout |
| `overlay.showTooltips` | `true` | Show aura, spell, and pattern tooltips on hover or keyboard focus |
| `overlay.maxRows` | `2` | Maximum tile rows before paging (`‹ ›`) activates (`1`–`6`) |
| `overlay.showPerformanceStatus` | `true` | Show the compact performance status line under the selector and above the hotbar |
| `screens.screenClassAllowlist` | `[]` | Fully-qualified class names for instrument screens from other mods that don't extend Genshin Instruments' `InstrumentScreen` |
| `visuals.particlesMode` | `ALL` | Floating music note particles: `ALL`, `MINIMAL`, or `NONE` |
| `visuals.reducedMotion` | `false` | Dampen particle drift/pulse and EI Earthquake camera shake (accessibility) |
| `visuals.showDuetCues` | `true` | Show connecting note trails during cosmetic duets |
| `visuals.duetSound` | `true` | Play local chime on duet cues |

---

## Visual Effects

When an aura is active, colored **floating music note particles** spawn across the full radius of the aura's effect range. The particles are tinted to match the aura's configured color — teal drifting notes for Zephyr's Blessing, crimson for Warcry Cadence, violet for Moonlit Passage, and so on. They gently rise, drift, pulse in size, and fade out.

Particle rendering is entirely client-side. If particles cause performance issues, use the `particlesMode` client config option to reduce or disable them.

---

## Smart Buff Handling

- **Strongest wins:** If a target already has a stronger version of the same effect from another source (e.g. a beacon or potion), the aura won't overwrite it.
- **Clean switching:** Changing auras instantly strips the old aura's effects from all targets. The mod tracks exactly which effects it applied to which entities and only removes its own.
- **Clean close:** Closing an instrument clears the aura and strips tracked effects while keeping your saved choice for that instrument.
- **Tier precedence:** When both stationary and mobile tiers could apply to the same player, stationary wins and suppresses the mobile tier (configurable).
- **Ambient effects:** Positive aura effects use the ambient flag (subtle swirling particles) to keep visual clutter low, while offensive debuffs use non-ambient particles so hits are clearly visible.
- **Per-instrument memory:** Your choice (`Default`, `Off`, or an explicit aura) is persisted per world, per instrument, and per tier.

---

## Compatibility

- **Genshin Instruments** (optional, since 1.5.0) — enables stationary screen-based instrument auras. All instrument screens are automatically detected via a reflection bridge that requires zero compile-time GI references.
- **Even More Instruments** (optional, requires GI) — all EMI screens extend Genshin Instruments' instrument screen and are automatically supported, including all 16 Note Block Instrument variants.
- **Immersive Melodies** (optional, tested `0.8.6` across `1.20.1`, `1.21.1`, `26.1.2`) — enables mobile passive tier via autoplay state (`melody` + `playing=true`) plus one optional server-side hook counting the free-play notes the server actually receives. When IM is absent the compat layer is a zero-cost no-op.
- **Iron's Spells 'n Spellbooks** (optional, `1.20.1` & `1.21.1`) — replaces the built-in auras with native spells. Tested with `1.20.1-3.16.4` and `1.21.1-3.16.4` (and `3.16.3`), alongside Iron's Lib `2.4.0`, Curios, GeckoLib, and Player Animator. Install on both server and client; other releases fall back to classic auras cleanly.
- **Other instrument mods** — use the `screenClassAllowlist` client config to add support for screens from mods that don't extend Genshin Instruments' instrument screen base class.

> **Backend requirement:** Effective Instruments needs at least one supported backend (Genshin Instruments and/or Immersive Melodies) to provide gameplay functionality. Without either, the mod loads cleanly and logs a warning, but no auras fire.

Effects from other mods (potion effects, beacons, etc.) are never stripped or overwritten unless the aura provides a stronger or equal version.

---

## Requirements

- **Minecraft & Loader:**
  - **Forge `1.20.1`:** Forge `47.4.0+` (tested `47.4.29`), Java 17
  - **NeoForge `1.21.1`:** NeoForge `21.1.194+` (tested `21.1.268`), Java 21
  - **NeoForge `26.1.2`:** NeoForge `26.1.2.22-beta+` (tested `26.1.2.130`), Java 25
- *At least one of:*
  - Genshin Instruments `5.0+` on `1.20.1` / `5.1+` on `1.21.1` (tested `5.0`, `5.1`, `5.2`; `5.2+` requires Architectury API `9.2+` / `13.0+`; *not yet available on `26.1.2`*)
  - Immersive Melodies `0.6.0+` (tested `0.8.6` on all three targets)
- *Optional:* Even More Instruments `6.0+` on `1.20.1` / `6.1.4+` on `1.21.1` (tested `6.1.4`, `6.2`; requires Genshin Instruments; *not yet available on `26.1.2`*)
- *Optional:* Iron's Spells 'n Spellbooks `3.16.x` on `1.20.1` & `1.21.1` (tested `3.16.4` & `3.16.3`; turns the auras into native spells; *not available on `26.1.2`*)

---

## Quick Start

1. Install the mod alongside at least one supported backend — Genshin Instruments (stationary), Immersive Melodies (mobile), or both.
2. **Stationary tier (GI):** Open any instrument in-game. Its unique aura auto-selects and the corresponding button appears in the top-right corner. Start playing — nearby allies receive the buff.
3. **Mobile tier (IM):** Hold an Immersive Melodies instrument and start a melody (or use free-play). A passive aura buff applies to you and nearby allies every pulse.
4. To customize auras, ship a datapack (`data/<namespace>/effectiveinstruments/aura/presets/<id>.json`) or drop override files into `config/effective_instruments/auras/` (`general.allowConfigOverrides`). Operators can change instrument mappings in-game with `/effectiveinstruments mapping`.
5. To change instrument mappings, ship a datapack (`instrument_map/` or `mobile_instrument_map/`), edit in-game with `/effectiveinstruments mapping`, or place override files in `config/effective_instruments/`.
6. Use `/effectiveinstruments reload` to apply changes without restarting.
7. Run `/effectiveinstruments diagnose` to confirm which backends the server detected.
