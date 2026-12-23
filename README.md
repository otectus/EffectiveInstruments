# Effective Instruments

A Minecraft mod (**Forge `1.20.1`**, **NeoForge `1.21.1`**, **NeoForge `26.1.2`**) that adds a server-authoritative **aura while playing** system to supported instrument backends. Select a positive (buff) or negative (debuff) aura — while you play notes, nearby allies receive beneficial potion effects, or nearby mobs take debuffs.

As of 1.5.0, both [Genshin Instruments](https://github.com/StavWasPlayZ/Genshin-Instruments) (stationary screen-based instruments) and [Immersive Melodies](https://www.curseforge.com/minecraft/mc-mods/immersive-melodies) (mobile passive instruments) are **optional backends**. Install either one — or both — and Effective Instruments adapts. Without either, the mod loads cleanly, logs a warning, and waits.

With [Iron's Spells 'n Spellbooks](https://www.curseforge.com/minecraft/mc-mods/irons-spells-n-spellbooks) installed (1.7.0+), the built-in auras become **native Iron's spells** instead.

## Documentation

Full player and server/modpack guides live in [`docs/`](docs/README.md):

- [Documentation hub](docs/README.md) — full index for players, server owners, and pack makers
- [Getting started](docs/GETTING_STARTED.md) — installation, backends, controls, and your first 10 minutes

## New in 1.7.1 — Latest Dependency Support & Multi-Loader Parity

- **Full multi-loader parity:** **Forge `1.20.1`** (`47.4.29`, floor `47.4.0`, Java 17), **NeoForge `1.21.1`** (`21.1.268`, floor `21.1.194`, Java 21), and **NeoForge `26.1.2`** (`26.1.2.130`, floor `26.1.2.22-beta`, Java 25) share the identical `84` presets, `31` stationary + `11` mobile mappings, `42` durability rows, commands, configs, and quarantined optional adapters on network protocol **6**. *(CurseForge `8387045` for `1.6.0` NeoForge `26.1.2` has no source in this repository; `neoforge-26.1.2/` provides a clean `1.7.1` build without bundling upstream mods.)*
- **Genshin Instruments `5.2` + Architectury API & Even More Instruments `6.2`:** Dual pre-classload adapter selects Architectury callbacks (`gi-5.2-architectury`) on `5.2+` or native loader buses on `5.0` (`1.20.1`) / `5.1` (`1.21.1`). Single authoritative note path ensures `RELEASE` never wears or casts; placed `keyboard_stand` (`has_keyboard=true`) normalizes cleanly and `violin_bow`/`looper` stay wear-free.
- **Immersive Melodies `0.8.6`:** Autoplay now checks both `melody` and `playing=true` (including `minecraft:` data component fallback on `1.21.1` / `26.1.2`) alongside verified `NoteBroadcastRequest.handle` free-play notes.
- **Iron's Spells 'n Spellbooks `3.16.4`:** Verified across `1.20.1-3.16.4` (`9702213`) and `1.21.1-3.16.4` (`9702219`) with Iron's Lib `2.4.0`, Curios `5.14.1`/`9.6.1`, GeckoLib `4.8.6`/`4.9.6`, and Player Animator `1.0.2-rc1`/`2.0.4`, backward-compatible with `3.16.3`. Validates mana before `SpellPreCastEvent` in `MANA_AND_INSTRUMENT` mode.
- **NPC updates:** `MCAReflection` probes both `net.conczin.mca` (MCA `7.7+`/`8.2.1`) and legacy `net.mca`, alongside `GuardVillagersReflection` hero-player fixes and NeoForge `26.1.2` ownership updates.

## 1.7.0 — Unified Release Highlights

1.7.0 merges the published CurseForge 1.6.0 (datapack data, client sync) with the GitHub 1.6.0 NPC work and adds the Iron's Spells integration. Highlights:

- **Datapack data.** Presets, instrument mappings and durability ship as datapack data and can be replaced by any datapack; `config/effective_instruments/` is an optional override layer that is never rewritten. Reloads publish everything at once; bad rows are reported and skipped. A client without any config shows exactly what the server runs.
- **First use works.** Your first aura choice (including the negative flute aura), the first note and Immersive Melodies autoplay all take effect immediately.
- **Default / Off / any allowed aura** per instrument, remembered per world. *Off* is practice mode. The selector has keyboard control (Alt+arrows, Alt+Enter), narration, paging and polarity shapes, and a compact status line tells you whether you are practising, waiting for notes, active (with target count), suppressed or broken.
- **The instrument you actually play.** Wear and the broken check use the hand (or placed keyboard/koto) you are playing; held notes count once; accessories never wear.
- **Fairer effects.** Two bards playing the same aura no longer cancel each other when one stops, and stronger potions or beacons are never stripped.
- **NPC bards play again** after their cooldown, are audible, respect every `[npcs]` setting and the per-chunk/owner/server caps, and their owners can set them to Automatic, Quiet or play a phrase. Optional enemy bards and cosmetic duets.
- **Operators** can inspect, edit, preview, apply, undo and export instrument mappings in-game.

Network protocol is **6**: client and server must both run `1.7.0` / `1.7.1` on the same Minecraft/loader target. See the [changelog](CHANGELOG.md#171---2026-12-12) for the full list and upgrade notes.

### Compatibility matrix

| Client \ Server | 1.6.x (either build) | 1.7.0 / 1.7.1 (protocol 6) |
|---|---|---|
| 1.6.x | as before | refused at login (protocol mismatch) |
| 1.7.0 / 1.7.1 | refused at login | ✔ |
| no Effective Instruments | vanilla rules | refused (EI is required on both sides) |

| Installed backends | Works |
|---|---|
| none | loads, warns, no gameplay |
| Genshin Instruments | stationary tier |
| GI + Even More Instruments | stationary tier, 31 instruments |
| Immersive Melodies 0.6+ | mobile tier, 11 instruments |
| GI + EMI + IM | both tiers |

## Iron's Spells 'n Spellbooks spells

Install a supported Iron's Spells 'n Spellbooks release (tested: **`1.20.1-3.16.4`**, **`1.21.1-3.16.4`**, and `3.16.3`; not yet available for NeoForge `26.1.2`) and every shipped instrument aura is replaced in memory by a curated native spell: 42 instruments, 84 positive and offensive auras, eight spells.

- **Support:** Healing Circle, Fortify, Cleanse.
- **Offense:** Frostwave, Heat Surge, Shockwave, Earthquake, Poison Splash.

Your music is the casting focus. The spell runs Iron's own implementation and visuals. EI decides who it reaches: offensive spells never hit you, your pets, your allies or your teammates, nor other players while PvP is off.

- **Paced by the performance.** A short warmup, then one cast per interval, sharing the spell's native cooldown with your spellbook. Note spam, chords, reopening the instrument, relogging or reloading cannot speed it up.
- **Nothing is rewritten.** Untouched shipped presets switch to spells in memory, and edited presets, disabled entries, custom presets and mappings keep exactly what you authored. Remove Iron's, or set `ironsSpellbooks.providerMode = "LEGACY"`, and the original potion auras return.
- **Custom spell presets.** Aura JSON schema 3 adds an `action` block: `{"type": "irons_spell", "spell": "irons_spellbooks:healing_circle", ...}`.
- **Safe on other releases.** Other Iron's versions are detected before any class is transformed, and EI falls back to its legacy auras with a log line.
- **Server-authoritative.** Tooltips, the status line and `/effectiveinstruments spells` show which spell an aura casts and why it is or isn't firing.

See [`docs/IRONS_SPELLS.md`](docs/IRONS_SPELLS.md) for tested versions, the full mapping table, configuration, and known limitations.

## New in 1.6.0 — Multi-mod NPC compatibility

Effective Instruments now generalizes from a player-only aura framework to a *generic LivingEntity* framework. Supported NPC mods can drive the aura pipeline themselves: hand a Touhou Maid a Windsong Lyre and she'll play it and apply the aura; equip a Recruits soldier with a flute and he'll perform between combats; an MCA villager can serenade her spouse.

**Supported NPC mods (9 adapters, all optional):**

| Mod | Tier | What it does |
|---|---|---|
| Recruits (`recruits`) | 1 | Plays during idle; reflection-cached owner / inventory / fleeing / should-rest gates |
| Guard Villagers (`guardvillagers`) | 1 | Plays when a Hero of the Village player is nearby; combat-priority 5 |
| Easy NPC (`easy_npc`) | 1 | `EasyNPC` marker interface; owner via `OwnableEntity` vanilla path |
| Doggy Talents Next (`doggytalents`) | 1 | OFFHAND binding; sitting OR docile-mode gate |
| Iron's Spells summons (`irons_spellbooks`) | 1 | `IMagicSummon.getSummoner()` for owner; performs while alive (the legacy summon-timer guard applies on releases that still expose it) |
| Ars Nouveau Starbuncle (`ars_nouveau`) | 1 | Plays when idle (ownerless — no friend/foe split based on tamer) |
| Touhou Little Maid (`touhou_little_maid`) | 1 | Goal-based; reads `IMaidTask.getUid()` for combat veto |
| MCA Reborn (`mca`) | 1 | Spouse-as-owner classification + plays instruments fully |
| Pehkui (`pehkui`) | library | Multiplies non-player aura radius by `ScaleTypes.BASE` scale |

Plus 21 curated entity-classification entries shipped for long-tail mods (Alex's Mobs, Friends & Foes, Twilight Forest, Cataclysm, Mowzie's Mobs, …) — see [`docs/NPC_BARDS.md`](docs/NPC_BARDS.md) and [`docs/COMPATIBILITY.md`](docs/COMPATIBILITY.md) for the per-mod breakdown.

**Modpack authors:** every classification is overridable via `data/effective_instruments/tags/entity_types/` tags or `config/effective_instruments/entity_classification.json`. Eight tags ship: `always_buff`, `always_debuff`, `ignore`, `force_performer`, `never_performer`, `treat_as_villager`, `treat_as_iron_golem`, `player_proxy_owner`. Since 1.7.0, tags under the mod-id namespace (`data/effectiveinstruments/...`) are honored too, and `ignore` means neither buffed nor attacked.

**Server admins:** `/effectiveinstruments npcs adapters | list [radius] [all] | diagnose <entity>` exposes the full runtime state of every NPC adapter.

**Player path unchanged.** Vanilla worlds with EI + GI + IM see byte-identical aura behavior to 1.5.0 — gated by the new `AuraBehaviorParityTest` regression test.

**Architecture invariant:** the `checkCompatAuditInvariant` gradle task fails the build if any class outside `compat/<modid>/` imports the target mod's runtime types. Each adapter is fully quarantined; reflection-defensive runtime keeps the mod loading cleanly when any NPC mod is absent.

## Features

- **Dual-polarity auras** — every instrument has a positive (support) aura *and* a negative (offensive) aura. Pick the one you want on each play session via the selector.
- **Instrument-specific auras, 1-to-1 unique** — 42 instruments across Genshin Instruments, Even More Instruments, and Immersive Melodies, each with its own distinct positive + offensive preset (84 unique auras total, 88 including user-custom ones).
- **Instrument durability** — instruments wear out with use (per-instrument NBT tag, no item-class modification needed) and can be repaired on an anvil with the configured material. Vanilla-style durability bar overlays every instrument slot. Creative-mode immunity is configurable.
- **Dual-tier system** — stationary tier for screen-based instruments (GI / EMI) and passive mobile tier for Immersive Melodies playback (autoplay + free-play).
- **Broad offensive targeting by default** — offensive auras hit every mob in range except the musician, their own pets, and other players' pets. Per-category fine-grained knobs remain available for admins.
- **Per-instrument memory** — manual aura overrides are remembered per-instrument within your session.
- **Server-authoritative** — all effects applied server-side, no cheating.
- **Automatic note detection** — hooks into the active backend's event API per-side (Genshin Instruments' `NoteSoundPlayedEvent` / `HeldNoteSoundPlayedEvent`, or the Immersive Melodies NBT/screen-open path). No extra key presses needed.
- **Fully configurable** — radius, timing, targeting rules, durability, and per-aura overrides for both tiers.
- **Compatible with Even More Instruments** — works on all EMI instrument screens (which extend Genshin Instruments) automatically.
- **Optional backends** — Genshin Instruments and Immersive Melodies are both optional in 1.5.0. Run with either, both, or neither (the mod loads quietly with no backend, and `/effectiveinstruments diagnose` tells you what's installed).

## Aura Presets

Every instrument ships with *two* unique presets: a positive (support) aura shown with a green border, and an offensive (debuff) aura shown with a red border. Pick between them via the selector icons in the top-right of the instrument screen.

### Stationary Tier — Positive (Genshin Instruments / Even More Instruments)

Each instrument has its own unique positive aura. Effects are refreshed as long as you keep playing on the instrument screen (or for up to 5 seconds after the last note).

| Instrument | Aura | Effects |
|---|---|---|
| Windsong Lyre | Zephyr's Blessing | Speed I |
| Vintage Lyre | Echoes of Antiquity | Regeneration I |
| Floral Zither | Bloom Veil | Absorption I + Saturation I |
| Glorious Drum | Warcry Cadence | Strength I + Resistance I |
| Nightwind Horn | Moonlit Passage | Night Vision + Slow Falling |
| Ukulele | Sunkissed Serenade | Luck I |
| Djem Djem Drum | Rhythm of the Earth | Haste I + Jump Boost I |
| Guitar | Wanderer's Anthem | Speed I + Jump Boost I |
| Keyboard | Harmonic Resonance | Regeneration I + Haste I |
| Koto | Tranquil Current | Water Breathing + Dolphin's Grace |
| Pipa | Silk Road Vigor | Speed I + Strength I |
| Saxophone | Smoky Allure | Hero of the Village I |
| Shamisen | Ghost Flame | Fire Resistance + Strength I |
| Trombone | Bulwark Fanfare | Resistance I + Absorption II |
| Violin | Heartstring Aria | Regeneration I + Absorption I |

Every EMI Note Block Instrument variant (harp, bass, basedrum, snare, hat, bell, chime, flute, guitar, xylophone, iron_xylophone, cow_bell, didgeridoo, bit, banjo, pling) also has its own unique positive aura — 16 more presets covering the full set. The full table lives in the generated `_README_INSTRUMENTS.txt` in your config directory and in the per-preset JSONs under `config/effective_instruments/auras/`.

### Stationary Tier — Offensive (all instruments)

Every instrument also has a unique offensive mirror. Offensive auras target every mob in range except pets (by default; see `offensiveTargeting` config). Selected offensive presets show a red border; affected mobs display standard (non-ambient) debuff particles so the hit lands visibly.

Examples:

| Instrument | Offensive Aura | Effects |
|---|---|---|
| Windsong Lyre | Zephyr's Wrath | Slowness II + Weakness I |
| Vintage Lyre | Echoes of Decay | Wither I + Mining Fatigue I |
| Floral Zither | Withering Bloom | Poison II + Weakness I |
| Glorious Drum | Battle Fanfare | Weakness II + Slowness I |
| Nightwind Horn | Ebon Dirge | Blindness + Nausea |
| Ukulele | Mischief Melody | Blindness + Poison I |
| Djem Djem Drum | Earth Tremor | Slowness I + Mining Fatigue II |

The full list of 31 offensive presets + 11 mobile offensive presets lives in `config/effective_instruments/auras/` after first launch. Every offensive id is 1-to-1 unique with an instrument — no duplicates across the shipped mapping.

> **Server Admin Note:** The *Smoky Allure* aura (Saxophone) grants Hero of the Village, which gives significant trade discounts from villagers. If this is too powerful for your server's economy, you can disable it by setting `"enabled": false` in `config/effective_instruments/auras/smoky_allure.json` and running `/effectiveinstruments reload`.

### Mobile Tier (Immersive Melodies)

When [Immersive Melodies](https://www.curseforge.com/minecraft/mc-mods/immersive-melodies) is installed, players holding a playing IM instrument receive a lighter, passive aura buff. Mobile auras are intentionally lighter — mostly a single Level-I effect, with shorter range and duration — than stationary auras for balance. If both tiers apply to the same player, the stationary tier takes precedence (configurable).

**Every aura is unique.** No two of the 84 shipped auras share an effect combination (1.7.0 gave nine mobile auras a secondary effect; each keeps its original effect first, so its icon and Iron's spell are unchanged). The startup audit warns when a pack introduces auras with identical effects.

| IM Instrument | Passive Aura | Effect | Offensive Aura | Effect |
|---|---|---|---|---|
| Flute | Windstep | Speed I + Dolphin's Grace | Gale Shock | Slowness I |
| Lute | Traveler's Hum | Luck I + Jump Boost I | Calamity's Chant | Poison I |
| Piano | Measured Tempo | Haste I | Iron Hammer | Weakness I |
| Vielle | Hearthsong | Regeneration I + Fire Resistance | Winter's Chill | Slowness I + Mining Fatigue I |
| Didgeridoo | Earthpulse | Jump Boost I | Stone Ward | Mining Fatigue I |
| Bagpipe | Steadfast Drone | Resistance I | Battle March | Weakness I + Nausea |
| Trumpet | Brass Call | Strength I | War Cry | Weakness I + Glowing |
| Tiny Drum | March Tap | Speed I + Haste I | War Drum | Slowness I + Glowing |
| Triangle | Clear Ping | Night Vision | Echoing Chill | Blindness |
| Handpan | Stillwater | Water Breathing | Abyssal Rattle | Nausea II |
| Ender Bass | Shade Resonance | Fire Resistance | Soul Tremor | Wither I + Darkness |

Mobile mappings ship as datapack data (`mobile_instrument_map/`) and can be overridden like the stationary mappings (see Instrument-Aura Mapping).

> **Note:** Mobile auras fire during autoplay, selected-melody playback and free play. Free play counts only notes the server actually receives, and wear is charged per playing pulse — browsing the melody list is free.

## How It Works

1. Open any instrument screen (from Genshin Instruments, Even More Instruments or Immersive Melodies)
2. The selector (top right) shows **Default** (the instrument's mapped aura), **Off** (practice) and every aura the server allows for that instrument; your last choice for this instrument is restored
3. Play notes — allies (positive) or mobs (offensive) within 16 blocks (configurable) are affected from the first qualifying note
4. Click another tile (or Alt+arrows, Alt+Enter) to switch; the server confirms every choice
5. Close the instrument — the aura's effects are released (mobile: after a short linger)

**Positive aura targeting (who receives buffs):**
- Yourself (always — polarity-enforced)
- Your own tamed animals (always — polarity-enforced)
- Other players in range (toggleable)
- Other players' pets, villagers, iron golems, passive mobs, hostile mobs (each toggleable)

**Offensive aura targeting (who receives debuffs):**
- Default: everything in range **except** the musician, their own pets, and other players' pets
- Admins who want fine-grained per-category control set `offensiveTargeting.includeAllNonPets = false` and toggle the individual include-knobs

Effects use a **strongest-wins** policy by default: if a target already has a stronger version of the same effect (e.g. Resistance II from a Beacon), the aura will not downgrade it. Pack authors can change this via `effectOverwritePolicy` in the server config.

## Instrument Durability

Every tracked instrument has an NBT-backed durability counter. Playing notes (stationary tier) or pulses (mobile tier) consumes durability; offensive auras consume it faster by a configurable multiplier. At 0 durability the instrument is "broken" — note events are canceled with a chat warning.

**Repair** via anvil:
- Combine two damaged copies for the vanilla-style +12% max bonus.
- Or consume the instrument's configured repair material (e.g. string, gold, bamboo) for `repairPerUnit` durability each.

**Visual feedback:** a vanilla-style durability bar renders at the bottom of every tracked instrument's item slot. Hidden at full, green→yellow→red as durability drops. Low-durability warning fires at 10% remaining; broken-instrument warning fires when the note is canceled.

**Creative immunity:** on by default (matches vanilla tool behavior). Flip `durability.creativeImmunity = false` to verify depletion in creative mode.

Defaults ship as datapack data (`data/effectiveinstruments/effectiveinstruments/aura/durability/effectiveinstruments.json`: max durability per instrument id, repair material, repair-per-unit); packs and the optional `config/effective_instruments/instrument_durability.json` can override rows. Items listed there, items in a mapping, and items tagged `effectiveinstruments:instruments` are tracked — other items from instrument mods (bows, records, accessories) are not. Admin subcommand: `/effectiveinstruments durability {get|set <n>|repair}`.

## Instrument-Aura Mapping

See the [datapack guide](docs/datapacks.md) to edit or add aura presets, map instruments, and tune durability.

Each instrument maps to a default aura and an allowed list. The shipped mapping lives in the jar at `data/effectiveinstruments/effectiveinstruments/aura/instrument_map/effectiveinstruments.json` (Immersive Melodies: `mobile_instrument_map/`). Layers, lowest first:

1. **Datapacks** — `data/<namespace>/effectiveinstruments/aura/instrument_map/<file>.json`. A row for the same instrument replaces the lower one.
2. **Config override** — `config/effective_instruments/instrument_auras.json` (`general.allowConfigOverrides`). Rows equal to the shipped default (as older versions generated them) are ignored.
3. **Operator edits** — `/effectiveinstruments mapping ...`, stored in `<world>/effectiveinstruments/mapping_overrides.json` (`general.allowOperatorMappingEdits`).

```json
{
  "schemaVersion": 2,
  "genshinstrument:windsong_lyre": {
    "default": "zephyrs_blessing",
    "allowed": ["zephyrs_blessing", "zephyrs_wrath", "moonlit_passage"]
  }
}
```

- **String form** (`"instrument": "aura"`) — single aura, default and only option
- **Object form** — `"default"` is what *Use instrument default* plays, `"allowed"` lists every choice (the default is always allowed). An explicit single-aura row stays single-aura.
- **Unmapped instruments** offer every enabled, selector-visible aura of their tier and have no default (the player chooses).

**Per-instrument memory:** your choice (Default, Off or an aura) is saved per instrument in the world and restored next time.

**In game:** `/effectiveinstruments mapping inspect stationary genshinstrument:windsong_lyre` shows the row and which layer supplied it; `edit` → `default`/`allow`/`disallow` → `preview` → `apply` stores an operator override (`undo` restores the previous edit, `export stationary` writes the whole mapping as datapack JSON).

## Commands

| Command | Permission | Description |
|---------|-----------|-------------|
| `/effectiveinstruments reload` | OP (level 2) | Reload all aura presets and instrument mappings |
| `/effectiveinstruments status` | Everyone | Your performance state (other players: OP) |
| `/effectiveinstruments aura [default\|off\|<aura>]` | Everyone | Show (clickable) or choose the held instrument's aura |
| `/effectiveinstruments durability {get\|set <n>\|repair}` | OP (level 2) | Inspect or edit held instrument durability |
| `/effectiveinstruments diagnose` | Everyone | Dump pipeline state (answers "why isn't my aura firing?") |
| `/effectiveinstruments reset-mappings [stationary\|mobile] [preview\|confirm\|restore]` | OP (level 2) | Preview, back up and remove the config mapping override, or restore the backup |
| `/effectiveinstruments mapping inspect\|edit\|default\|allow\|disallow\|preview\|apply\|discard\|remove\|undo\|export` | OP (level 2) | Edit instrument mappings in-game (world-scoped) |
| `/effectiveinstruments bard <entity> [info\|mode automatic\|quiet\|play\|aura ...]` | Owner / OP | Control a companion bard (also: sneak + empty hand on the NPC) |
| `/effectiveinstruments data` | OP (level 2) | Data layers, counts and the last reload's problems |
| `/effectiveinstruments spells` | Everyone | Spell provider state (Iron's version, hooks) and catalog summary |
| `/effectiveinstruments spells list [page]` | Everyone | Every aura with its resolved action (legacy effects or spell), availability and reason |
| `/effectiveinstruments npcs adapters \| list [radius] [all] \| diagnose <entity>` | Everyone | NPC adapter state and per-entity diagnostics |
| `/effectiveinstruments help` | Everyone | Print config location and command summary |

## Requirements

| Dependency | Version | Required? | Purpose |
|------------|---------|-----------|---------|
| Minecraft + Loader | Forge `1.20.1` (`47.4.0+`, tested `47.4.29`), NeoForge `1.21.1` (`21.1.194+`, tested `21.1.268`), or NeoForge `26.1.2` (`26.1.2.22-beta+`, tested `26.1.2.130`) | Yes | Base game & loader |
| Genshin Instruments | `5.0+` (`1.20.1` tested `5.0`, `5.2`; `1.21.1` tested `5.1`, `5.2` + Architectury on `5.2`) | No | Enables stationary instrument-screen aura support |
| Even More Instruments | `6.0+` (`1.20.1` & `1.21.1`, tested `6.1.4`, `6.2`) | No | Adds more Genshin-style stationary instruments (requires GI) |
| Immersive Melodies | `0.6.0+` (tested `0.8.6` on `1.20.1`, `1.21.1`, `26.1.2`) | No | Enables mobile/passive instrument aura support |
| Iron's Spells 'n Spellbooks | `1.20.1-3.16.x` / `1.21.1-3.16.x` (tested `3.16.4`, compat `3.16.3`) | No | Replaces the built-in auras with native spells (`1.20.1` & `1.21.1`). Requires Iron's Lib `2.4.0`, Curios, GeckoLib, Player Animator on both server and client |

> Effective Instruments requires **at least one supported instrument backend** to provide gameplay functionality. Install Genshin Instruments for stationary screen-based instruments, Immersive Melodies for mobile instruments, or both. Without either, the mod loads but does nothing in-game; `/effectiveinstruments diagnose` will report `Backends: genshin=absent immersive_melodies=absent`.

## Configuration

`server.toml` and `client.toml` are created in `config/effective_instruments/`. Aura presets, mappings and durability are datapack data; files in `config/effective_instruments/` (`auras/*.json`, `instrument_auras.json`, `mobile_instrument_auras.json`, `instrument_durability.json`) are optional overrides and are never generated or rewritten.

New in 1.7.0: `general.allowConfigOverrides`, `general.allowOperatorMappingEdits`, `general.immediateApplyMinIntervalTicks`, `general.practiceModeWearsInstrument`, `offensiveTargeting.preset` (`FROM_FLAGS` | `BROAD` | `HOSTILES_ONLY`), `[duets]`, and `npcs.cue*`, `npcs.performanceTicks`, `npcs.companionControls`, `npcs.enemyBards`. Client: `overlay.showTooltips`, `overlay.maxRows`, `overlay.showPerformanceStatus`, `visuals.showDuetCues`, `visuals.duetSound`.

### Server Config (`effective_instruments/server.toml`)

#### General
| Option | Default | Range | Description |
|--------|---------|-------|-------------|
| `enabled` | `true` | — | Master enable/disable |
| `noteWindowTicks` | `100` | 20–600 | Ticks after last note before aura deactivates (100 = 5s) |
| `auraTickIntervalTicks` | `10` | 1–100 | How often effects are refreshed |
| `defaultRadius` | `16` | 1–64 | Aura range in blocks |
| `effectOverwritePolicy` | `REFRESH_TIES` | enum | How new effects interact with pre-existing ones (see below) |
| `noteThresholdMin` | `1` | 1–32 | Minimum notes in the sliding window to activate the aura |
| `noteThresholdWindowTicks` | `40` | 1–600 | Size of the sliding window for `noteThresholdMin` |
| `debugMode` | `false` | — | Emit per-tick diagnostics (noisy, keep off in production) |

**`effectOverwritePolicy` values:**
- `NEVER_OVERWRITE` — only apply when target has no effect of this type
- `STRONGER_ONLY` — overwrite only if new amplifier is strictly greater
- `REFRESH_TIES` — overwrite if new amplifier ≥ existing *(default; legacy behavior)*
- `ALWAYS` — always overwrite regardless of existing amplifier

#### Targeting — Positive (`positiveTargeting`)

Musician-self and own-pets are always included (polarity-enforced).

| Option | Default | Description |
|--------|---------|-------------|
| `includeOtherPlayers` | `true` | Other players in range receive effects |
| `includeOtherPlayerPets` | `true` | Other players' tamed pets receive effects |
| `includeVillagers` | `true` | Villagers & wandering traders receive effects |
| `includeIronGolems` | `true` | Iron golems receive effects |
| `includePassiveMobs` | `false` | Passive mobs (cows, sheep, etc.) receive effects |
| `includeHostileMobs` | `false` | Hostile mobs receive effects (usually a trap) |
| `maxTargetsPerTick` | `32` | Hard cap on entities buffed per musician per tick |

#### Targeting — Offensive (`offensiveTargeting`)

Musician-self and own-pets are always excluded (polarity-enforced).

| Option | Default | Description |
|--------|---------|-------------|
| `enabled` | `true` | Master toggle for negative-polarity auras |
| `includeAllNonPets` | `true` | Broad mode: hit every mob except pets, ignoring per-category knobs below |
| `includeOtherPlayers` | `true` | (fine-grained) Other players receive debuffs |
| `includeOtherPlayerPets` | `false` | (fine-grained) Other players' pets receive debuffs |
| `includeVillagers` | `false` | (fine-grained) Villagers receive debuffs |
| `includeIronGolems` | `false` | (fine-grained) Iron golems receive debuffs |
| `includePassiveMobs` | `false` | (fine-grained) Passive mobs receive debuffs |
| `includeHostileMobs` | `true` | (fine-grained) Hostile mobs receive debuffs |
| `maxTargetsPerTick` | `32` | Hard cap on entities debuffed per musician per tick |
| `durabilityCostMultiplier` | `2` | Offensive play wears the instrument N× faster |

`petEntityTypeAllowlist` (list of entity type IDs) stays on the legacy `targeting` block — extends the pet classifier beyond `TamableAnimal` / `AbstractHorse`.

#### Durability (`durability`)

| Option | Default | Range | Description |
|--------|---------|-------|-------------|
| `enabled` | `true` | — | Master toggle for durability + broken-state gating |
| `creativeImmunity` | `true` | — | Creative players' instruments don't wear out (flip to `false` to verify depletion) |
| `costPerNote` | `1` | 1–8 | Durability consumed per stationary note |
| `costPerMobilePulse` | `1` | 1–8 | Durability consumed per mobile pulse |
| `defaultMax` | `1200` | 1–100000 | Fallback max when an instrument is missing from `instrument_durability.json` |
| `anvilCombineBonusPercent` | `12` | 0–100 | Vanilla-style bonus when combining two damaged copies |

#### Mobile Tier (Immersive Melodies)

These settings are under `[mobileTier]` and only take effect when Immersive Melodies is installed. When IM is absent, they are harmless no-ops.

| Option | Default | Range | Description |
|--------|---------|-------|-------------|
| `enabled` | `true` | — | Master toggle for mobile tier |
| `pulseIntervalTicks` | `20` | 5–100 | How often (in ticks) mobile effects refresh (20 = 1s) |
| `lingerTicks` | `60` | 0–200 | How long effects linger after the player stops playing |
| `defaultRadius` | `8` | 1–32 | Mobile aura range when JSON radius is `-1` |
| `maxTargetsPerTick` | `16` | 1–256 | Entity cap per mobile musician per pulse |
| `allowSelfBuff` | `true` | — | Musician receives their own mobile effects |
| `includeOtherPlayers` | `true` | — | Other players in range receive mobile effects |
| `includeTamedPets` | `false` | — | Tamed pets in range receive mobile effects (off by default) |
| `suppressWhenStationaryActive` | `true` | — | Stationary tier suppresses mobile for the same player |

### Client Config (`effective_instruments/client.toml`)

| Option | Default | Range | Description |
|--------|---------|-------|-------------|
| `showOverlay` | `true` | — | Show aura selector on instrument screens |
| `overlayScale` | `1.0` | 0.5–2.0 | Button scale factor |
| `compactMode` | `false` | — | Smaller button layout |
| `particlesMode` | `ALL` | ALL / MINIMAL / NONE | Particle effects when aura is active |
| `reducedMotion` | `false` | — | Dampen aura particle drift and pulse (accessibility) |
| `screenClassAllowlist` | `[]` | — | Fallback class names for non-GI instrument screens |

## Building from Source

- **Forge 1.20.1** (repository root): requires **Java 17** (`./gradlew build`, `./gradlew runGameTestServer`). Output: `build/libs/effectiveinstruments-<version>.jar`.
- **NeoForge 1.21.1** (`neoforge-1.21.1/`): requires **Java 21** (`/home/otectus/Projects/.mcmod-tools/gradlew-quiet.sh neoforge-1.21.1 build` or `./gradlew build` inside `neoforge-1.21.1/`). Output: `neoforge-1.21.1/build/libs/effectiveinstruments-neoforge-1.21.1-<version>.jar`.
- **NeoForge 26.1.2** (`neoforge-26.1.2/`): requires **Java 25**. Output: `neoforge-26.1.2/build/libs/effectiveinstruments-neoforge-26.1.2-<version>.jar`.

Optional integrations are `compileOnly` and resolved from Curse Maven / Modrinth on first build (use `gradle.properties` in each subproject for pinned IDs). Dev runtime flags: `-PdevRuntimeGenshin=true`, `-PdevRuntimeGenshinLegacy=true`, `-PdevRuntimeEmi=true` (implies Genshin), `-PdevRuntimeIrons=true`, `-PdevRuntimeIm=true`, `-PdevRuntimeImJar=<path>`.

Run headless GameTests against real dependencies:

```bash
./gradlew runGameTestServer -PdevRuntimeIrons=true -PdevRuntimeGenshin=true -PdevRuntimeIm=true
```

Without the flags, only the profile check runs. It fails if the run's profile does not
match the flags.

## Integration for Third-Party Instrument Mods

The package `com.crims.effectiveinstruments.api` contains the stable
integration surface. Third-party instrument mods can drive aura
lifecycle events without depending on Genshin Instruments:

```java
// Full played-note behaviour (1.7.0): session binding to the hand, held-note
// phases, broken-instrument gate, immediate application and wear.
EffectiveInstrumentsAPI.notifyInstrumentOpen(player, myInstrumentId, InteractionHand.MAIN_HAND);
boolean broken = EffectiveInstrumentsAPI.notifyNotePlayed(player,
        EffectiveInstrumentsAPI.NoteContext.held(myInstrumentId, InteractionHand.MAIN_HAND));
// ... later:
EffectiveInstrumentsAPI.notifyInstrumentClose(player);
```

The pre-1.7.0 calls (`notifyInstrumentOpen(player)`, `notifyInstrumentIdReceived`,
`notifyNotePlayed(player)`) keep compiling; `notifyNotePlayed(player)` only records
activity (the periodic tick applies the aura, no wear). Map your instrument ids in a
datapack (`instrument_map/`) and, for wear without a mapping, tag them
`effectiveinstruments:instruments`.

Only classes under `.api` are part of the supported integration surface.
Everything else is internal and may change between releases.

## Technical Details

- **Optional backend quarantine (1.5.0)** — Genshin Instruments is loaded only when `ModList.get().isLoaded("genshinstrument")` returns true at common-setup. The GI event handler (`compat/genshin/GenshinInstrumentEventHandler`) is the only class that imports `com.cstav.genshinstrument`; it is registered manually on the Forge event bus by the compat bootstrap. The client-side `GenshinInstrumentScreenBridge` uses `Class.forName` + cached `Method` lookups to detect GI instrument screens and read `getInstrumentId()` without compile-time references to GI types. Result: zero `NoClassDefFoundError` risk when GI is absent.
- Subscribes to Genshin Instruments' `NoteSoundPlayedEvent` and `HeldNoteSoundPlayedEvent` for note detection — no custom note packets, no mixins.
- Subscribes to `InstrumentOpenStateChangedEvent` for instrument open/close tracking.
- Custom packets: `SelectAuraC2SPacket` (aura selection, carrying the catalog revision since 1.7.0), `InstrumentOpenC2SPacket` (instrument ID) and `SyncAuraSelectionS2CPacket` (authoritative choice: mode, aura, reason, rejected). 1.7.0 adds `SyncAuraCatalogS2CPacket` (server-resolved catalog), `SyncInstrumentDataS2CPacket` (durability view and wear policy), `PerformanceStatusS2CPacket` (status indicator), `DuetCueS2CPacket`, `SpellStatusS2CPacket` (spell status line) and `ClientPresentationC2SPacket` (particle / reduced-motion preferences); every message declares its direction. Wire protocol **6** since 1.7.0.
- Client overlay injected via `ScreenEvent.Init.Post` using `event.addListener()`.
- All Even More Instruments screens extend GI's instrument screen base class, so the GI-screen-bridge detection covers EMI when GI is also installed.
- Night Vision aura uses 260-tick duration to avoid the vanilla flicker warning.
- **Backend-agnostic note pipeline** — `StationaryInstrumentNoteService` owns the broken-state gate, polarity-aware durability damage, aura record + immediate-apply, and the per-player broken/low-durability message throttles. The GI event handler is a thin adapter that unwraps the GI event into a `ServerPlayer` + optional instrument id and delegates here.
- **Immersive Melodies bridge** reads only `ModList.isLoaded` + vanilla `ItemStack` NBT (`playing` boolean) + Forge item registry — no IM classes imported, no reflection. 1.7.0 adds one optional, non-required server-side mixin on IM's `NoteBroadcastRequest.handle`, so free-play counts only notes the server actually received. When IM is absent, the compat layer is a zero-cost no-op.
- **Iron's Spells provider (1.7.0)** — `compat/irons_spellbooks/` is the only code that imports Iron's types. Narrowly scoped mixins live in a non-required config (`effectiveinstruments.irons.mixins.json`) whose plugin verifies the Iron's version family and every pinned hook signature in the untransformed class files before any transformation. Gameplay hooks apply all-or-nothing, and every hook is inert outside an EI cast. See [`docs/IRONS_SPELLS.md`](docs/IRONS_SPELLS.md).
- **Dual-tier architecture**: shared `AuraApplicator` handles effect application, target gathering, and cleanup for both tiers. Mobile tier uses its own config group and separate mapping file.
- **Durability via NBT on foreign items**: the mod doesn't own any instrument `Item` classes, so `maxDamage` can't be set. Instead, durability is tracked under a custom NBT tag (`EIDurability`) with a `IItemDecorator` client-side for the visual bar.

## License

Effective Instruments is licensed under the [GNU General Public License v3.0](LICENSE) (`GPL-3.0-only`) as of 1.7.0. Earlier releases were published under MIT.
