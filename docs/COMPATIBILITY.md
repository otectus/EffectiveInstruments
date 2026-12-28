# Compatibility

Effective Instruments (`1.8.0`, protocol `7`) supports **Forge `1.20.1`**, **NeoForge `1.21.1`**, and **NeoForge `26.1.2`** and is built around **quarantined optional integrations**: every external mod dependency is optional (`compileOnly` at build time and gated via `ModList.isLoaded` or bytecode verification at runtime), so the mod loads cleanly with any combination of backends and companions.

> [!NOTE]
> **NeoForge `26.1.2` clean replacement vs. legacy CurseForge file `8387045`:** The legacy standalone `1.6.0` NeoForge `26.1.2` CurseForge file (`8387045`, July 2026) bundled third-party instrument content under a separate `com.otectus.effectiveinstruments` tree whose source does not exist in this repository. The `neoforge-26.1.2/` subproject is a clean, unbundled replacement built from unified `com.crims.effectiveinstruments` sources. It shares full `1.8.0` code, schema, matcher, command, and data parity, while **runtime stationary GI/EMI and native Iron's Spells gameplay remain unavailable on `26.1.2`** until matching upstream `26.1.2` releases exist. **Immersive Melodies `0.8.6` (`Df2CVklY`)** and third-party `EffectiveInstrumentsAPI` integrations are fully active and verified on `26.1.2`.

## Multiplayer and client/server rules

- **Required on both sides:** Network protocol is **7** (`effectiveinstruments:main`). Client and server must both run Effective Instruments `1.8.0` on the same Minecraft/loader target; `1.7.x` (protocol `6`), `1.6.x`, and vanilla clients are refused cleanly at login handshake. Existing `1.7.x` world saves, `AuraSelections`, `CompanionSettings`, `SpellCooldownLedger`, and `<world>/effectiveinstruments/mapping_overrides.json` migrate unchanged.
- **Server-authoritative sync:** On login and after every `/effectiveinstruments reload`, `/reload`, or operator mapping edit, the server sends the resolved aura catalog (`SyncAuraCatalogS2CPacket`, including visibility-filtered `1.8.0` pattern metadata) and durability/instrument table (`SyncInstrumentDataS2CPacket`) to all clients. Clients without local JSON overrides see the server's exact preset list, spell descriptions, pattern hints, repair materials, and durability bars. World pattern seeds (`pattern_seed.json`) are never transmitted over the network; note tokens are omitted from packets when `hintVisibility` is `PROGRESS_ONLY` or `HIDDEN` (when `FULL`, tokens are sent for UI display and are not cryptographically hidden from a modified client).
- **Backend parity:** Install Genshin Instruments, Even More Instruments, Immersive Melodies, and Iron's Spells 'n Spellbooks on **both client and server** whenever you enable them.

## Instrument backends

| Mod (`modId`) | Version | Tier | How Effective Instruments integrates |
|---|---|---|---|
| **Genshin Instruments** (`genshinstrument`) | `5.0+` on `1.20.1` / `5.1+` on `1.21.1` (tested `5.0`, `5.1`, `5.2`) | Stationary | Dual pre-classload adapter: subscribes to Architectury `Event` callbacks on `5.2+` (`gi-5.2-architectury`, requires Architectury `9.2+` on `1.20.1` / `13.0+` on `1.21.1`) or native loader buses on `5.0`/`5.1` (`gi-5.0-forge`, `gi-5.1-neoforge`); injects the selector widget onto `InstrumentScreen` via reflection (`GenshinInstrumentScreenBridge`). Available on `1.20.1` & `1.21.1` |
| **Even More Instruments** (`evenmoreinstruments`) | `6.0+` on `1.20.1` / `6.1.4+` on `1.21.1` (tested `6.1.4`, `6.2`) | Stationary | Requires Genshin Instruments; all `24` instruments (`8` core + `16` note-block variants) extend GI's screen and note events automatically. Placed `keyboard_stand` normalizes to `keyboard` when `has_keyboard=true`; accessories (`violin_bow`, `bachi`, records, `looper`) never wear |
| **Immersive Melodies** (`immersive_melodies`) | `0.6.0+` (tested `0.8.6` on `1.20.1`, `1.21.1`, `26.1.2`) | Mobile | Reads held `ItemStack` NBT / `DataComponents` (`melody` + `playing=true`, checking `minecraft:` component ID fallback on `1.21.1`/`26.1.2`) for autoplay and uses a non-required server mixin (`ImHookPlugin` → `NoteBroadcastRequest.handle`) for verified free-play notes. Selector overlay renders directly on IM screens |
| **Other instrument mods** | Any | Stationary | Mods can call `EffectiveInstrumentsAPI` (`ResourceLocation` on `1.20.1`/`1.21.1`, `Identifier` on `26.1.2`), or pack makers can add screen classes to `screens.screenClassAllowlist` (`client.toml`) and tag items `#effectiveinstruments:instruments` |

> [!NOTE]
> If Immersive Melodies' free-play mixin cannot verify (`ImHookPlugin`), autoplay continues working normally, while open-screen free-play falls back to legacy potion auras without wear (spell auras and required melodic patterns require verified playback).

### Note-identity capability matrix (`1.8.0` Melodic Aura Invocation)

Ordered note-pattern invocation (`SELECTED_PATTERN` and `PATTERN_SELECTS_AURA`) relies strictly on authoritative server-observed note identities — never audio DSP, client "pattern complete" packets, or autoplay booleans. Run `/effectiveinstruments diagnose` or `/effectiveinstruments status` to inspect the live matrix on your server:

| Performance path | `1.20.1` Forge | `1.21.1` NeoForge | `26.1.2` NeoForge | Canonical note domain & pattern behavior |
|---|---|---|---|---|
| **GI `5.2` / `5.0` / `5.1` manual tap & held attack** | `NOTE_IDENTITY_VERIFIED` | `NOTE_IDENTITY_VERIFIED` | `UNAVAILABLE` *(no upstream GI 26.1.2)* | `grid_3x7` (`L1..H7`), `grid_2x7` (`L1..H7` Horn), `drum_djem_2x4` (`D1..D8`), `drum_glorious` (`DON`, `KA`). Held `RELEASE` never advances |
| **EMI `6.2` / `6.1.4` grid & placed instruments** | `NOTE_IDENTITY_VERIFIED` | `NOTE_IDENTITY_VERIFIED` | `UNAVAILABLE` *(no upstream EMI 26.1.2)* | `grid_3x7` (`L1..H7`), including Pipa regular/tremolo and placed `keyboard_stand` (`has_keyboard=true`) / `koto`. Accessories & `looper` excluded |
| **EMI `6.2` / `6.1.4` `*_note_block_instrument` (16 items)** | `NOTE_IDENTITY_VERIFIED` | `NOTE_IDENTITY_VERIFIED` | `UNAVAILABLE` *(no upstream EMI 26.1.2)* | `grid_noteblock_3x8` (`F#3..F#5` from server-verified `NoteSoundMetadata.pitch()` `-12..+12`) |
| **IM `0.8.6` manual free-play (`NoteBroadcastRequest`)** | `NOTE_IDENTITY_VERIFIED` | `NOTE_IDENTITY_VERIFIED` | `NOTE_IDENTITY_VERIFIED` | `midi_chromatic` (`C-1..G9`, e.g. `C4`, `D#4`/`Eb4`, from server-verified MIDI `tone` `0..127`, `velocity > 0`; default generator alphabet `C4..C5`; `velocity <= 0` releases ignored) |
| **IM `0.8.6` autoplay (`playing=true` + `melody`)** | `ACTIVITY_ONLY` | `ACTIVITY_ONLY` | `ACTIVITY_ONLY` | Boolean playback flag does not prove note order. Withheld under `REQUIRE_MANUAL_VERIFIED` (default); plays saved/default aura without switching under `LEGACY_FALLBACK` |
| **`EffectiveInstrumentsAPI` (`VerifiedNoteContext`)** | `NOTE_IDENTITY_VERIFIED` | `NOTE_IDENTITY_VERIFIED` | `NOTE_IDENTITY_VERIFIED` | Validated against the instrument's `NoteDomain` (`custom` or hardware domain) for both player and `notifyNpcNotePlayed` paths |
| **Legacy `EffectiveInstrumentsAPI` & default `NpcCue`** | `ACTIVITY_ONLY` | `ACTIVITY_ONLY` | `ACTIVITY_ONLY` | Activity-only; player path follows `unverifiedBackendPolicy`, NPC path follows `npcPatternPolicy` (`LEGACY_AUTOMATIC` default) |

## Iron's Spells 'n Spellbooks (`irons_spellbooks`)

- **Tested releases (`1.20.1` & `1.21.1`):**
  - **Forge `1.20.1`:** `1.20.1-3.16.4` (CurseForge `9702213`; backward-compatible with `3.16.3`) with Iron's Lib `1.20.1-2.4.0`, Curios `5.14.1+1.20.1`, GeckoLib `4.8.6`, Player Animator `1.0.2-rc1+1.20`.
  - **NeoForge `1.21.1`:** `1.21.1-3.16.4` (CurseForge `9702219`) with Iron's Lib `1.21.1-2.4.0`, Curios `9.6.1+1.21.1`, GeckoLib `4.9.6`, Player Animator `2.0.4+1.21.1`.
  - *(Note: Iron's Spells 'n Spellbooks does not have a NeoForge `26.1.2` release.)*
- **Two independent integrations:**
  - **Spell provider** (`[ironsSpellbooks]`): Uses a non-required mixin config (`effectiveinstruments.irons.mixins.json`). Before any class loads, `IronsHookPlugin` verifies that the Iron's version starts with `<mc>-3.16.` and that all `10` pinned gameplay method/call-site signatures match in the Iron's jar. If verification fails (such as on `3.4.x` or `3.15.x`), all gameplay hooks skip cleanly and `AUTO` falls back to legacy potion auras. `3` optional presentation hooks (`MagicManager.spawnParticles`, `CameraShakeManager.addCameraShake`, `EarthquakeAoe`/`PoisonSplash` tick attribution) verify independently.
  - **Summon performer adapter** (`[npcs.irons_spellbooks]`): Open-range compatible (`3.4+` and `3.16.x`); allows Iron's summons to play held instruments using `IMagicSummon.getSummoner()` and `SetSummonOwnerEvent` caching.
- **Uninstalling Iron's from a world:** EI itself stores no blocking world data when Iron's is removed and restores legacy potion auras automatically. However, Iron's Spells registers the `irons_spellbooks:pocket_dimension` dimension type, which vanilla refuses to load if Iron's is removed without clearing that dimension entry from `level.dat`.

## NPC and library adapters

All `8` NPC performer adapters plus `Pehkui` load via `ServiceLoader` only when their mod ID is present (`ModList.isLoaded`):

| Mod (`modId`) | Minimum tested / targeted version | Role | Key caveats |
|---|---|---|---|
| `recruits` | `1.15.0+` | Performer + `OWN_PET` / `ALLY` | Scans backpack inventory; `respectRecruitsFaction` honors shared owner UUID only (Recruits diplomacy relations are not read) |
| `guardvillagers` | `1.6.15+` | Performer + owner | Falls back to nearest Hero of the Village player within `heroPlayerRadius` (`24`); stops while patrolling |
| `easy_npc` | `5.0+` | Performer | Profession swaps rebuild AI goals; goal re-attaches on rejoin or `/effectiveinstruments reload` |
| `doggytalents` | `1.18.64+` | Performer | Off-hand preferred; requires sitting or `DOCILE` mode by default; minimum `100`-tick cooldown |
| `irons_spellbooks` | `3.4+` / `3.16.x` | Performer + owner cache | `3.4.x` honors `minSummonTimerRemaining`; `3.16.x` binds to summon liveness; unresolved owner blocks offensive casts |
| `ars_nouveau` | `4.0+` | Performer (Starbuncle) | Ownerless performer; `allowFamiliars` config key is reserved (no-op) |
| `touhou_little_maid` | `1.5.0+` | Performer | Buff-only by default (`allowOffensiveAuras = false`); pauses during `attack`/`combat`/`guard` tasks; supports both stationary instruments and Brain-driven native Immersive Melodies performances |
| `mca` | `7.0+` / `8.0+` | Performer + spouse `OWN_PET` | Supports both `net.conczin.mca` (MCA `7.7+`/`8.2.1`) and `net.mca` packages; married partner UUID counts as owner (`respectRelationships = true`); excludes zombie/hostile MCA villagers and temporary display props (`mca:temporary`, `townstead:prop`, `mca_suite:temporary_prop`); pauses while sleeping, trading, panicking, working chores, or detained/restrained (including **MCA: Crime** custody/restraint and shared busy/detained markers); supports `Sneak + Use` companion controls on MCA `7.8+` (`1.21.1` / `26.1.2`) via `EntityInteractSpecific` click deduplication |
| `pehkui` | `3.0+` | Library hook | Scales non-player aura radius by `ScaleTypes.BASE` (`0.1–8.0` clamp); players are never scaled |

> [!IMPORTANT]
> **Verification status:** Dedicated server startups, adapter activation, reload revision checks, GameTests, and unit tests are verified on the pinned dependencies for Forge `1.20.1` (all 9 adapters), NeoForge `1.21.1` (all 9 adapters), and NeoForge `26.1.2` (`guardvillagers`, `easy_npc`, `mca`). Live graphical client walkthroughs across all optional UI screens have not been run in a GUI session. Run `/effectiveinstruments npcs adapters` and `/effectiveinstruments npcs diagnose <entity>` if an NPC mod update changes entity internals.

## Long-tail entity classifications (curated defaults)

`config/effective_instruments/entity_classification.json` ships `21` curated entries for mods whose entities don't require custom Java adapters (skipped silently when those mods aren't installed):

- **Alex's Mobs (`alexsmobs`):** `capuchin_monkey`, `gorilla` → `OWN_PET` (`requireTamed: true`)
- **Friends & Foes (`friendsandfoes`):** `tuff_golem` → `IRON_GOLEM`; `glare` → `PASSIVE_MOB`
- **Twilight Forest (`twilightforest`):** `hydra`, `naga`, `lich`, `loyal_zombie` → `HOSTILE_MOB`
- **Cataclysm (`cataclysm`):** `ignis`, `netherite_monstrosity`, `ender_guardian`, `the_harbinger` → `HOSTILE_MOB`
- **Mowzie's Mobs (`mowziesmobs`):** `umvuthana` → `PASSIVE_MOB`; `ferrous_wroughtnaut`, `naga` → `HOSTILE_MOB`
- **Dungeons Mobs (`dungeons_mobs`):** `vindicator_armored`, `pillager_royal_guard` → `HOSTILE_MOB`
- **Born in Chaos (`born_in_chaos_v1`):** `soldier_undead` → `HOSTILE_MOB`
- **Eidolon (`eidolon`):** `zombie_brute`, `wraith` → `HOSTILE_MOB`
- **Graveyard (`graveyard`):** `ghouling` → `HOSTILE_MOB`
- *(Note: **More Villagers** uses `minecraft:villager`, which already classifies as `VILLAGER`.)*

## Potion & protection mod behavior

- **Beacons and stronger potions:** Under `effectOverwritePolicy = REFRESH_TIES` (default), EI never overwrites a higher-amplifier effect (such as Resistance II from a Beacon) and only removes effects recorded in `EffectLedger` that still match EI's own amplifier, ambient flag, and expected expiry window.
- **Protection & spell mods:** Player spell casts post Iron's `SpellPreCastEvent` and `SpellOnCastEvent`, and NPC spell casts post EI's cancelable `PerformanceSpellCastEvent`, letting claim/protection/addon mods cancel or inspect musical casts cleanly.
