# Effective Instruments

A Minecraft mod (**Forge `1.20.1`**, **NeoForge `1.21.1`**, **NeoForge `26.1.2`**) that adds a server-authoritative **aura while playing** system to supported instrument backends. Select a positive (buff) or negative (debuff) aura — while you play notes, nearby allies receive beneficial potion effects, or nearby mobs take debuffs.

As of 1.5.0, both [Genshin Instruments](https://github.com/StavWasPlayZ/Genshin-Instruments) (stationary screen-based instruments) and [Immersive Melodies](https://www.curseforge.com/minecraft/mc-mods/immersive-melodies) (mobile passive instruments) are **optional backends**. Install either one — or both — and Effective Instruments adapts. Without either, the mod loads cleanly, logs a warning, and waits.

With [Iron's Spells 'n Spellbooks](https://www.curseforge.com/minecraft/mc-mods/irons-spells-n-spellbooks) installed (1.7.0+), the built-in auras become **native Iron's spells** instead.

## Documentation

Full player and server/modpack guides live in [`docs/`](docs/README.md):

- [Documentation hub](docs/README.md) — full index for players, server owners, and pack makers
- [Getting started](docs/GETTING_STARTED.md) — installation, backends, controls, and your first 10 minutes

## New in 1.8.0 — Melodic Aura Invocation & 1.7.2 NPC Safety

- **Opt-in Melodic Aura Invocation (`LEGACY_ACTIVITY` default unchanged):** Pack authors and server operators can opt individual instruments (or defaults via `[melodicInvocation]`) into **`SELECTED_PATTERN`** (pick an aura, then play its note sequence) or **`PATTERN_SELECTS_AURA`** (play different sequences on one instrument to invoke and switch allowed auras). Recognition depends on **note order rather than rhythm**, with `Off` (`∅`) preserved for free practice.
- **Fixed sequences or deterministic world-seeded generation (mapping schema v3):** Author `2–12` canonical tokens (`L1`–`H7`, `DON`/`KA`, `D1`–`D8`, `F#3`–`F#5`, or MIDI `C-1`–`G9`) or enable `generatePatterns` (`<world>/effectiveinstruments/pattern_seed.json`, duplicate- and prefix-free, stable across restarts/reloads until `/effectiveinstruments mapping seed reroll` or `seed set`).
- **Authoritative backend note identity & truthful capabilities:** Verified on **Genshin Instruments `5.2`** (Architectury) & legacy **`5.0` / `5.1`**, **Even More Instruments `6.2` / `6.1.4`**, and **Immersive Melodies `0.8.6`** manual free-play (`velocity <= 0` releases ignored). Activity-only paths such as IM autoplay keep playing audio normally while respecting `REQUIRE_MANUAL_VERIFIED` (or optional `LEGACY_FALLBACK`). *(`neoforge-26.1.2/` is a clean unbundled `1.8.0` build supporting Immersive Melodies `0.8.6` and `EffectiveInstrumentsAPI`; GI, EMI, and Iron's Spells have no upstream `26.1.2` builds yet.)*
- **Accessible hints, operator commands & Iron's Spells conservation:** Status line and tooltips show non-color-only step markers (`◆` matched / `◇` remaining + `k/N`, plus next-note token when `FULL`) under `FULL`, `PROGRESS_ONLY`, or `HIDDEN` (`HintVisibility`), plus `/effectiveinstruments aura guide` and `/effectiveinstruments mapping policy|fallback|hints|latch|pattern|seed`. Pattern completion enters existing `PerformanceSpellScheduler` warmup without bypassing spell cooldowns or mana.
- **Includes all `1.7.2` + `1.8.0` NPC & MCA Reborn hardening:** Brain-driven **Touhou Little Maid** Immersive Melodies playback discovery, temporary display-prop filtering (`townstead:prop`, `mca_suite:temporary_prop`, `mca:temporary`), infected/hostile/panicking/busy MCA villager exclusions, **MCA: Crime** restraint/detention & generic busy-state guards (`NpcInteractionGuard`), NeoForge `EntityInteractSpecific` companion click deduplication, `LOWEST`-priority canceled-death guards, and `melodicInvocation.npcPatternPolicy`.

## Previously in 1.7.1 — Latest Dependency Support & Multi-Loader Parity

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

Network protocol is **7** in `1.8.0` (up from `6` in `1.7.0`–`1.7.2`): client and server must both run `1.8.0` on the same Minecraft/loader target (`1.7.x` world saves, configs, operator overrides, and saved selections upgrade seamlessly). See the [changelog](CHANGELOG.md#180---2026-12-25) for the full list and upgrade notes.

### Compatibility matrix

| Client \ Server | 1.6.x | 1.7.0 – 1.7.2 (protocol 6) | 1.8.0 (protocol 7) |
|---|---|---|---|
| 1.6.x | as before | refused at login | refused at login |
| 1.7.0 – 1.7.2 | refused at login | ✔ | refused at login (protocol mismatch) |
| 1.8.0 | refused at login | refused at login (protocol mismatch) | ✔ |
| no Effective Instruments | vanilla rules | refused (EI is required on both sides) | refused (EI is required on both sides) |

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
- **Instrument-specific auras, 1-to-1 unique** — 42 instruments across Genshin Instruments, Even More Instruments, and Immersive Melodies, each with its own distinct positive + offensive preset (84 unique auras shipped).
- **Instrument durability** — instruments wear out with use (`EIDurability` NBT on Forge `1.20.1`; `effectiveinstruments:durability` Data Component on NeoForge `1.21.1` / `26.1.2`, migrating legacy `CUSTOM_DATA` cleanly) and can be repaired on an anvil with the configured material or by combining two copies. Vanilla-style durability bar overlays every tracked instrument slot. Creative-mode immunity is configurable.
- **Dual-tier system** — stationary tier for screen-based instruments (GI / EMI) and passive mobile tier for Immersive Melodies playback (autoplay + free-play).
- **Broad offensive targeting by default** — offensive auras hit every mob in range except the musician, their own pets, and other players' pets. Per-category fine-grained knobs and presets (`FROM_FLAGS`, `BROAD`, `HOSTILES_ONLY`) remain available for admins.
- **Per-instrument memory** — choices (`Default`, `Off`, or an explicit aura) are persisted per world, per instrument, and per tier.
- **Server-authoritative** — all effects, spells, durability, and pattern matching run server-side, no cheating.
- **Automatic note detection** — hooks into the active backend's event API per-side (Genshin Instruments' `NoteSoundPlayedEvent` / `HeldNoteSoundPlayedEvent`, or Immersive Melodies playback state + free-play `NoteBroadcastRequest`). No extra global keybinds needed.
- **Fully configurable** — radius, timing, targeting rules, durability, spells, NPC bards, melodic invocation, and per-aura overrides for both tiers.
- **Compatible with Even More Instruments** — works on all EMI instrument screens (which extend Genshin Instruments) automatically.
- **Optional backends** — Genshin Instruments and Immersive Melodies are both optional in 1.5.0+. Run with either, both, or neither (the mod loads quietly with no backend, and `/effectiveinstruments diagnose` tells you what's installed).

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

Every EMI Note Block Instrument variant (harp, bass, basedrum, snare, hat, bell, chime, flute, guitar, xylophone, iron_xylophone, cow_bell, didgeridoo, bit, banjo, pling) also has its own unique positive aura — 16 more presets covering the full set. See [`docs/INSTRUMENTS_AND_AURAS.md`](docs/INSTRUMENTS_AND_AURAS.md) for the complete 42-instrument / 84-aura reference, or inspect `data/effectiveinstruments/effectiveinstruments/aura/presets/` inside the mod JAR.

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

All 31 stationary offensive presets and 11 mobile offensive presets ship as datapack data inside the JAR (`data/effectiveinstruments/effectiveinstruments/aura/presets/`) and are listed in [`docs/INSTRUMENTS_AND_AURAS.md`](docs/INSTRUMENTS_AND_AURAS.md). Every offensive id is 1-to-1 unique with an instrument — no duplicates across the shipped mapping.

> **Server Admin Note:** The *Smoky Allure* aura (Saxophone) and *Chiming Revival* (Bell Note Block Instrument) grant Hero of the Village, which gives significant trade discounts from villagers. If this is too powerful for your server's economy, disable either preset via `"enabled": false` in a datapack or config override (`config/effective_instruments/auras/<id>.json`) and run `/effectiveinstruments reload`.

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

Every tracked instrument has a persistent durability meter (`EIDurability` NBT on Forge `1.20.1`; synced `effectiveinstruments:durability` Data Component on NeoForge `1.21.1` / `26.1.2`, which transparently migrates legacy `CUSTOM_DATA` `"EIDurability"` stacks on read). Playing notes (stationary tier) or pulses (mobile tier) consumes durability; offensive auras consume it faster by a configurable multiplier. At 0 durability the instrument is "broken" — note events are canceled with a chat warning (broken items remain in your inventory until repaired). Placed block instruments and temporary display props (`mca:temporary`, `townstead:prop`, `mca_suite:temporary_prop`) are exempt from durability wear.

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
  "schemaVersion": 3,
  "genshinstrument:windsong_lyre": {
    "default": "zephyrs_blessing",
    "allowed": ["zephyrs_blessing", "zephyrs_wrath", "moonlit_passage"]
  }
}
```

`schemaVersion` `1`, `2`, and `3` are supported; schema `3` (`1.8.0+`) adds optional per-instrument `activationPolicy`, `unverifiedFallback`, `hintVisibility`, `latchScope`, `noteDomain`, `patterns`, and `generatePatterns` fields (see [`docs/PACK_AUTHORS.md`](docs/PACK_AUTHORS.md#instrument-mapping-schema-v2--v3--180-melodic-aura-invocation)).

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
| `/effectiveinstruments aura [default\|off\|<aura>\|guide]` | Everyone | Show (clickable), choose the held instrument's aura, or view allowed pattern hints (`1.8.0+`) |
| `/effectiveinstruments durability {get\|set <n>\|repair}` | OP (level 2) | Inspect or edit held instrument durability |
| `/effectiveinstruments diagnose` | Everyone | Dump pipeline state, backend note-identity capabilities, and pattern progress |
| `/effectiveinstruments reset-mappings [stationary\|mobile] [preview\|confirm\|restore]` | OP (level 2) | Preview, back up and remove the config mapping override, or restore the backup |
| `/effectiveinstruments mapping inspect\|edit\|default\|allow\|disallow\|policy\|fallback\|hints\|latch\|pattern fixed\|generated\|auto\|clear\|seed [show\|reroll\|set]\|preview\|apply\|discard\|remove\|undo\|export` | OP (level 2) | Edit instrument mappings, activation policies, fixed/generated patterns, and world pattern seeds in-game (world-scoped) |
| `/effectiveinstruments bard <entity> [info\|mode automatic\|quiet\|play\|aura ...]` | Owner / OP | Control a companion bard (also: sneak + empty hand on the NPC) |
| `/effectiveinstruments data` | OP (level 2) | Data layers, counts and the last reload's problems |
| `/effectiveinstruments spells` | Everyone | Spell provider state (Iron's version, hooks) and catalog summary |
| `/effectiveinstruments spells list [page]` | Everyone | Every aura with its resolved action (legacy effects or spell), availability and reason |
| `/effectiveinstruments npcs adapters \| list [radius] [all] \| diagnose <entity>` | Everyone | NPC adapter state and per-entity diagnostics |
| `/effectiveinstruments help` | Everyone | Print config location and command summary |

## Requirements

| Dependency | Version | Required? | Purpose |
|------------|---------|-----------|---------|
| Minecraft + Loader | Forge `1.20.1` (`47.4.0+`, tested `47.4.29`, Java 17), NeoForge `1.21.1` (`21.1.194+`, tested `21.1.268`, Java 21), or NeoForge `26.1.2` (`26.1.2.22-beta+`, tested `26.1.2.130`, Java 25) | Yes | Base game & loader |
| Genshin Instruments | `5.0+` on `1.20.1` / `5.1+` on `1.21.1` (tested `5.0`, `5.1`, `5.2`; `5.2+` requires Architectury `9.2+` / `13.0+`; *not yet released for `26.1.2`*) | No | Enables stationary instrument-screen aura support |
| Even More Instruments | `6.0+` on `1.20.1` / `6.1.4+` on `1.21.1` (tested `6.1.4`, `6.2`; *not yet released for `26.1.2`*) | No | Adds more Genshin-style stationary instruments (requires GI) |
| Immersive Melodies | `0.6.0+` (tested `0.8.6` on `1.20.1`, `1.21.1`, `26.1.2`) | No | Enables mobile/passive instrument aura support |
| Iron's Spells 'n Spellbooks | `1.20.1-3.16.x` / `1.21.1-3.16.x` (tested `3.16.4`, compat `3.16.3`; *not available on `26.1.2`*) | No | Replaces the built-in auras with native spells (`1.20.1` & `1.21.1`). Requires Iron's Lib `2.4.0`, Curios, GeckoLib, Player Animator on both server and client |

> Effective Instruments requires **at least one supported instrument backend** to provide gameplay functionality. Install Genshin Instruments for stationary screen-based instruments, Immersive Melodies for mobile instruments, or both. Without either, the mod loads but does nothing in-game; `/effectiveinstruments diagnose` will report `Backends: genshin=absent immersive_melodies=absent`.

## Configuration

- **Server config:** `<world>/serverconfig/effective_instruments/server.toml` (place a copy at `defaultconfigs/effective_instruments/server.toml` for modpack defaults across new worlds).
- **Client config:** `config/effective_instruments/client.toml`.
- **Optional JSON overrides:** `config/effective_instruments/` (`auras/*.json`, `instrument_auras.json`, `mobile_instrument_auras.json`, `instrument_durability.json`) layer over datapacks when `general.allowConfigOverrides = true` and are never generated or rewritten. `config/effective_instruments/entity_classification.json` is generated on first run with 21 curated mod mob overrides.

For the full key-by-key reference covering `[general]`, `[duets]`, `[positiveTargeting]`, `[offensiveTargeting]`, `[mobileTier]`, `[durability]`, `[ironsSpellbooks]`, `[npcs]` (plus all per-mod `[npcs.<modid>]` sections), `[melodicInvocation]`, and `client.toml`, see [`docs/CONFIGURATION.md`](docs/CONFIGURATION.md).

### Server Config Highlights (`<world>/serverconfig/effective_instruments/server.toml`)

#### General (`[general]`)
| Option | Default | Range | Description |
|--------|---------|-------|-------------|
| `enabled` | `true` | — | Master enable/disable |
| `noteWindowTicks` | `100` | 20–600 | Ticks after last note before aura deactivates (100 = 5s) |
| `auraTickIntervalTicks` | `10` | 1–100 | How often effects are refreshed |
| `defaultRadius` | `16` | 1–64 | Aura range in blocks |
| `effectOverwritePolicy` | `REFRESH_TIES` | enum | `NEVER_OVERWRITE`, `STRONGER_ONLY`, `REFRESH_TIES`, or `ALWAYS` |
| `noteThresholdMin` | `1` | 1–32 | Minimum notes in the sliding window to activate the aura |
| `noteThresholdWindowTicks` | `40` | 1–600 | Size of the sliding window for `noteThresholdMin` |
| `allowConfigOverrides` | `true` | — | Layer `config/effective_instruments/` JSON overrides over datapacks |
| `allowOperatorMappingEdits` | `true` | — | Allow `/effectiveinstruments mapping` world overrides |
| `immediateApplyMinIntervalTicks` | `4` | 1–40 | Minimum ticks between immediate per-note area scans |
| `practiceModeWearsInstrument` | `true` | — | Whether playing with `Off` selected wears durability |
| `debugMode` | `false` | — | Emit per-tick diagnostics (noisy, keep off in production) |

#### Targeting (`[positiveTargeting]` & `[offensiveTargeting]`)
- **`[positiveTargeting]`:** Musician and own pets are always included; `includeOtherPlayers` (`true`), `includeOtherPlayerPets` (`true`), `includeVillagers` (`true`), `includeIronGolems` (`true`), `includePassiveMobs` (`false`), `includeHostileMobs` (`false`), `maxTargetsPerTick` (`32`).
- **`[offensiveTargeting]`:** Musician and own pets are always excluded; `enabled` (`true`), `includeAllNonPets` (`true`), `preset` (`FROM_FLAGS` | `BROAD` | `HOSTILES_ONLY`), per-category fine-grained toggles, `maxTargetsPerTick` (`32`), `durabilityCostMultiplier` (`2`).
- `targeting.petEntityTypeAllowlist` (`[]`) adds extra domesticated entity IDs (prefer tags or `entity_classification.json` for owner-aware control).

#### Durability (`[durability]`)
`enabled` (`true`), `creativeImmunity` (`true`), `costPerNote` (`1`), `costPerMobilePulse` (`1`), `defaultMax` (`1200`), `anvilCombineBonusPercent` (`12`).

#### Mobile Tier (`[mobileTier]`)
No-ops when Immersive Melodies is absent. Targeting inherits from `[positiveTargeting]` and `[offensiveTargeting]`: `enabled` (`true`), `pulseIntervalTicks` (`20`), `lingerTicks` (`60`), `defaultRadius` (`8`), `maxTargetsPerTick` (`16`), `suppressWhenStationaryActive` (`true`).

#### Melodic Aura Invocation (`[melodicInvocation]`, `1.8.0+`)
| Option | Default | Values / Range | Description |
|--------|---------|----------------|-------------|
| `defaultActivationPolicy` | `LEGACY_ACTIVITY` | `LEGACY_ACTIVITY`, `SELECTED_PATTERN`, `PATTERN_SELECTS_AURA` | Default invocation mode for instruments without a row override |
| `unverifiedBackendPolicy` | `REQUIRE_MANUAL_VERIFIED` | `REQUIRE_MANUAL_VERIFIED`, `LEGACY_FALLBACK` | Behavior on activity-only paths (such as IM autoplay) when a pattern is required |
| `npcPatternPolicy` | `LEGACY_AUTOMATIC` | `LEGACY_AUTOMATIC`, `REQUIRE_VERIFIED_EMITTER`, `QUIET_WHEN_REQUIRED` | How NPC bards behave on pattern-required instruments |
| `defaultHintVisibility` | `FULL` | `FULL`, `PROGRESS_ONLY`, `HIDDEN` | Default pattern hint exposure in tooltips, status line, and `aura guide` |
| `patternInactivityResetTicks` | `200` | `40–1200` | Silence window before unfinished partial pattern progress resets (`10s`) |
| `defaultGeneratedLength` | `5` | `2–12` | Default note count for world-seeded generated patterns |

Also configured in `server.toml`: `[duets]`, `[ironsSpellbooks]`, and `[npcs]` + `[npcs.<modid>]` (full tables in [`docs/CONFIGURATION.md`](docs/CONFIGURATION.md)).

### Client Config (`config/effective_instruments/client.toml`)

| Section / Option | Default | Range | Description |
|--------|---------|-------|-------------|
| `overlay.showOverlay` | `true` | — | Show aura selector on instrument screens |
| `overlay.overlayScale` | `1.0` | 0.5–2.0 | Button scale factor |
| `overlay.compactMode` | `false` | — | Smaller button layout (`14px` vs `18px` base) |
| `overlay.showTooltips` | `true` | — | Show aura/spell/pattern tooltips on hover or keyboard focus |
| `overlay.maxRows` | `2` | 1–6 | Maximum tile rows before paging (`‹ ›`) activates |
| `overlay.showPerformanceStatus` | `true` | — | Show compact status line under the selector and above the hotbar |
| `screens.screenClassAllowlist` | `[]` | — | Fallback class names for non-GI instrument screens |
| `visuals.particlesMode` | `ALL` | `ALL` / `MINIMAL` / `NONE` | Particle effects when aura is active (synced to server) |
| `visuals.reducedMotion` | `false` | — | Dampen particle drift/pulse and disable EI Earthquake camera shake (synced) |
| `visuals.showDuetCues` | `true` | — | Show connecting `aura_note` particle trails during cosmetic duets |
| `visuals.duetSound` | `true` | — | Play local chime on duet cues |

## Building from Source

- **Forge 1.20.1** (repository root): requires **Java 17** (`./gradlew build`, `./gradlew runGameTestServer`). Output: `build/libs/effectiveinstruments-<version>.jar`.
- **NeoForge 1.21.1** (`neoforge-1.21.1/`): requires **Java 21** (`./gradlew build` inside `neoforge-1.21.1/`). Output: `neoforge-1.21.1/build/libs/effectiveinstruments-neoforge-1.21.1-<version>.jar`.
- **NeoForge 26.1.2** (`neoforge-26.1.2/`): requires **Java 25** (`./gradlew build` inside `neoforge-26.1.2/`). Output: `neoforge-26.1.2/build/libs/effectiveinstruments-neoforge-26.1.2-<version>.jar`.

Optional integrations are `compileOnly` and resolved from Curse Maven / Modrinth on first build (use `gradle.properties` in each subproject for pinned IDs). Dev runtime flags: `-PdevRuntimeGenshin=true`, `-PdevRuntimeGenshinLegacy=true`, `-PdevRuntimeEmi=true` (implies Genshin), `-PdevRuntimeIrons=true`, `-PdevRuntimeIm=true`, `-PdevRuntimeImJar=<path>`.

Run headless GameTests against real dependencies:

```bash
./gradlew runGameTestServer -PdevRuntimeIrons=true -PdevRuntimeGenshin=true -PdevRuntimeIm=true
```

Without the flags, only the profile check runs. It fails if the run's profile does not
match the flags.

## Integration for Third-Party Instrument Mods

The package `com.crims.effectiveinstruments.api` contains the stable
integration surface (uses `ResourceLocation` on Forge `1.20.1` / NeoForge `1.21.1`, and `Identifier` on NeoForge `26.1.2`). Third-party instrument mods can drive aura lifecycle events and 1.8.0 melodic pattern invocation without depending on Genshin Instruments:

```java
// 1.8.0 verified note-identity pipeline (supports Melodic Aura Invocation):
EffectiveInstrumentsAPI.notifyInstrumentOpen(player, myInstrumentId, InteractionHand.MAIN_HAND);
boolean broken = EffectiveInstrumentsAPI.notifyNotePlayed(player,
        EffectiveInstrumentsAPI.VerifiedNoteContext.held(myInstrumentId, InteractionHand.MAIN_HAND, "C4"));
// Non-player verified emitters (satisfies npcPatternPolicy = REQUIRE_VERIFIED_EMITTER):
EffectiveInstrumentsAPI.notifyNpcNotePlayed(npcEntity, instrumentStack,
        EffectiveInstrumentsAPI.VerifiedNoteContext.held(myInstrumentId, InteractionHand.MAIN_HAND, "C4"));
// Query runtime backend capabilities:
NoteIdentityCapability giCap = EffectiveInstrumentsAPI.getStationaryNoteCapability();
NoteIdentityCapability imManualCap = EffectiveInstrumentsAPI.getMobileManualNoteCapability();
NoteIdentityCapability imAutoplayCap = EffectiveInstrumentsAPI.getMobileAutoplayNoteCapability();
// ... later:
EffectiveInstrumentsAPI.notifyInstrumentClose(player);
```

The `1.7.0` activity-only `NoteContext` overload (`notifyNotePlayed(player, NoteContext.held(...))`) and pre-1.7.0 calls (`notifyInstrumentOpen(player)`, `notifyInstrumentIdReceived`, `notifyNotePlayed(player)`) remain source- and binary-compatible (`ACTIVITY_ONLY` under pattern policies). Map your instrument ids in a datapack (`instrument_map/` or `mobile_instrument_map/`) and, for wear without a mapping, tag them `#effectiveinstruments:instruments`.

Only classes under `.api` are part of the supported integration surface.
Everything else is internal and may change between releases.

## Technical Details

- **Optional backend quarantine (1.5.0+)** — Genshin Instruments is loaded only when `ModList.get().isLoaded("genshinstrument")` returns true at common-setup. On `1.20.1` / `1.21.1`, `GenshinInstrumentsCompat` probes `NoteSoundPlayedEvent` before class loading and selects either `Genshin52EventAdapter` (Architectury `Event` callbacks for GI `5.2+`) or `Genshin50LegacyEventAdapter` / `Genshin51LegacyEventAdapter` (native loader buses for GI `5.0`/`5.1`), delegating into `GenshinNoteBridge`. On client, `GenshinInstrumentScreenBridge` uses `Class.forName` + cached `Method` lookups to detect GI/EMI instrument screens and read `getInstrumentId()` without compile-time GI references. Result: zero `NoClassDefFoundError` risk when GI is absent.
- Subscribes to Genshin Instruments' `NoteSoundPlayedEvent`, `HeldNoteSoundPlayedEvent`, and `InstrumentOpenStateChangedEvent` — no custom GI note packets, no GI mixins.
- Custom packets (`SimpleChannel` on Forge `1.20.1`; `CustomPacketPayload` + `StreamCodec` on NeoForge `1.21.1` / `26.1.2`): `SelectAuraC2SPacket`, `InstrumentOpenC2SPacket`, `ClientPresentationC2SPacket`, `SyncAuraSelectionS2CPacket`, `SyncAuraCatalogS2CPacket` (extended in `1.8.0` with visibility-filtered pattern views and note domains), `SyncInstrumentDataS2CPacket`, `PerformanceStatusS2CPacket` (extended in `1.8.0` with `WAITING_PATTERN` and `PATTERN_UNSUPPORTED` phases), `DuetCueS2CPacket`, and `SpellStatusS2CPacket`. Wire protocol **7** in `1.8.0` (up from `6` in `1.7.0`–`1.7.2`).
- Client overlay injected via `ScreenEvent.Init.Post` using `event.addListener()`.
- All Even More Instruments screens extend GI's instrument screen base class, so the GI-screen-bridge detection covers EMI when GI is also installed.
- Night Vision aura uses 260-tick duration to avoid the vanilla flicker warning.
- **Backend-agnostic note pipeline** — `StationaryInstrumentNoteService` owns the broken-state gate, polarity-aware durability damage, verified note-token routing into `OrderPatternMatcher`, aura record + immediate-apply, and the per-player broken/low-durability message throttles.
- **Immersive Melodies bridge** reads only `ModList.isLoaded` + held `ItemStack` NBT (`1.20.1`) / `DataComponents` (`1.21.1` & `26.1.2`, checking `immersive_melodies:` with `minecraft:` fallback) + item registry — no IM classes imported, no reflection. A non-required server-side mixin (`ImHookPlugin` → `NoteBroadcastRequest.handle`) observes server-verified free-play notes (`tone`, `velocity`, ignoring `velocity <= 0` releases). When IM is absent, the compat layer is a zero-cost no-op.
- **Iron's Spells provider (`1.20.1` & `1.21.1`)** — `compat/irons_spellbooks/` is the only code that imports Iron's types. Narrowly scoped mixins live in a non-required config (`effectiveinstruments.irons.mixins.json`) whose plugin verifies the Iron's version family (`3.16.x`) and every pinned hook signature in the untransformed class files before any transformation. Gameplay hooks apply all-or-nothing, and every hook is inert outside an EI cast. See [`docs/IRONS_SPELLS.md`](docs/IRONS_SPELLS.md).
- **Dual-tier architecture**: shared `AuraApplicator` handles effect application, target gathering, and `EffectLedger` cleanup for both tiers. Mobile tier uses its own config group and separate mapping file.
- **Durability on foreign items**: the mod doesn't own any instrument `Item` classes, so `maxDamage` can't be set. Instead, durability is tracked under `EIDurability` NBT on Forge `1.20.1` and a persistent, network-synced `effectiveinstruments:durability` `DataComponentType<Integer>` on NeoForge `1.21.1` / `26.1.2` (migrating legacy `CUSTOM_DATA` `"EIDurability"` on read), with a client-side `IItemDecorator` for the visual bar.

## License

Effective Instruments is licensed under the [GNU General Public License v3.0](LICENSE) (`GPL-3.0-only`) as of 1.7.0. Earlier releases were published under MIT.
