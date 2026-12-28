# FAQ and troubleshooting

## Getting started and backends

**I installed Effective Instruments, where are the instruments?**
Effective Instruments adds no craftable instruments of its own. Install **Genshin Instruments** (and optionally **Even More Instruments**) and/or **Immersive Melodies** to obtain playable instruments.

**Why did nothing happen when I opened an instrument?**
1. Run `/effectiveinstruments diagnose` and verify at least one backend says `active`.
2. Make sure you actually **played notes** (or started autoplay / free-play notes in Immersive Melodies). Merely opening a screen or browsing the IM melody list does not trigger auras.
3. Check the selector in the top-right corner — if `∅` (**Off / practice**) is selected, switch back to `D` (**Default**) or an aura tile.
4. If playing a **placed** Keyboard or Koto, stay within `8` blocks of it.

**Can `1.6.x` or `1.7.x` clients join a `1.8.0` server (or can vanilla clients join without the mod)?**
No. Effective Instruments `1.8.0` uses network protocol **7** (`1.7.0`–`1.7.2` used protocol **6**), so both client and server must run `1.8.0` on the same Minecraft/loader target. Existing `1.7.x` worlds, configs, operator overrides, and saved aura choices upgrade automatically without changes.

**Why does my instrument say "Play pattern — ..." or "Manual verified notes required for pattern invocation"?**
The server or modpack enabled `1.8.0` **Melodic Aura Invocation** (`SELECTED_PATTERN` or `PATTERN_SELECTS_AURA`) on that instrument:
- Play the notes in the listed **order** using the instrument's normal note keys (rhythm/tempo is not graded; pauses up to `patternInactivityResetTicks` are fine). Run `/effectiveinstruments aura guide` while holding the instrument to view learnable pattern hints when `hintVisibility` allows.
- On **Immersive Melodies**, autoplay (`playing=true`) only reports playback activity, not verified player-performed note sequences, so `REQUIRE_MANUAL_VERIFIED` requires playing manual notes on the IM keyboard.
- Switch the selector to `∅` (**Off**) whenever you want to practice melodies freely without triggering auras or spells. Operators can revert an instrument to default activity mode via `/effectiveinstruments mapping edit <tier> <instrument>`, `/effectiveinstruments mapping policy LEGACY_ACTIVITY` (or `default`), and `/effectiveinstruments mapping apply`.

## Auras, targeting, and overlapping songs

**Why isn't my offensive aura hitting a mob (or another player)?**
Run `/effectiveinstruments diagnose` while holding or playing the instrument — the `Targets within native radius` / `Offensive targeting` lines show why candidates were excluded (`SELF_PROTECTED`, `ALLY_PROTECTED`, `PVP_DISABLED`, `TEAM_PROTECTED`, `IGNORED`, `OWNER_UNRESOLVED`, `CATEGORY_DISABLED`). Common reasons:
- **Server PvP is off** or you share a scoreboard team with friendly fire disabled.
- **The mob is tamed or owned by you** (including Recruits, Guard Villagers under Hero of the Village, Iron's summons, and married MCA villagers).
- **The mob is in `#effective_instruments:ignore`**.
- **An Iron's wave spell needs line of sight** (`Frostwave`, `Heat Surge`, `Shockwave` require clear line of sight to targets).

**Why does my Immersive Melodies instrument say "Mobile aura paused — stationary aura active"?**
When `mobileTier.suppressWhenStationaryActive` is `true` (default), playing a stationary GI/EMI instrument pauses your mobile aura so both tiers don't stack from one player. Close the stationary instrument (or set that config option to `false`) to resume mobile auras.

**Will my aura strip a Beacon or a stronger Potion effect?**
No. Under the default `REFRESH_TIES` policy, EI never overwrites stronger effects, and when stopping or switching auras, it only removes effects that still match EI's own contribution in `EffectLedger`.

## Durability and repair

**My instrument suddenly stopped playing auras and says it's broken!**
Its durability (`EIDurability` NBT on `1.20.1` Forge, or the `effectiveinstruments:durability` Data Component on `1.21.1`/`26.1.2` NeoForge — which transparently migrates legacy `CUSTOM_DATA` `"EIDurability"`) reached `0`. Put it in an anvil with its repair material (shown in the item tooltip and [Durability and repair](DURABILITY_AND_REPAIR.md)) or combine two copies of the same instrument.

**Why did my violin bow or record not get a durability bar?**
Only actual playable instruments are tracked; accessories such as violin bows, bachi, records, and loopers are intentionally excluded.

**How can I test durability depletion in Creative mode?**
Set `durability.creativeImmunity = false` in `<world>/serverconfig/effective_instruments/server.toml` (or use `/effectiveinstruments durability set <n>`).

## Iron's Spells 'n Spellbooks

**I installed Iron's Spells, why am I still getting potion effects instead of spells?**
Run `/effectiveinstruments spells`. Common causes:
- **Unsupported Iron's version:** EI's spell provider targets the `3.16.x` family (`1.20.1-3.16.x` / `1.21.1-3.16.x`, tested `3.16.3` & `3.16.4`). Older lines like `3.4.x` or `3.15.x` fall back to legacy potion auras safely.
- **`providerMode = "LEGACY"`** or **`replaceBuiltInDefaults = false`** is set in `server.toml`.
- **The preset JSON was customized:** Edited presets keep their authored potion effects unless you add `"provider": "irons_spells"`.

**Why didn't Cleanse cast when I played my Nightwind Horn / Koto / Ukulele?**
`Cleanse` checks whether at least one admitted ally currently has a removable harmful status effect (ignoring `cleanse_immune` effects). If nobody is debuffed, EI skips the cast and saves your cooldown.

**Why doesn't Shockwave charge Creepers?**
EI blocks Shockwave's Creeper lightning transformation by default (`ironsSpellbooks.allowMobTransformations = false`). Normal spellbook casts are unaffected.

**Why didn't Earthquake or Healing Circle follow me when I walked away?**
Spell fields (`Healing Circle`, `Earthquake`, `Poison Splash`) are cast on the ground (`PERFORMER_GROUND`) where you perform and are removed when you stop playing or move past session limits.

## NPC bards

**Why isn't my Recruit, Guard, Dog, Maid, or MCA villager playing their instrument?**
Run `/effectiveinstruments npcs diagnose <entity>` and read `Last inhibition` and `canPerformNow`:
- **Offline owner:** `npcs.requireOwnerOnline = true` (default) requires the owner player to be online (exception: ownerless Starbuncles and unmarried MCA villagers).
- **Wrong slot:** **Doggy Talents** dogs prefer the **off-hand** (`OFF_HAND`) and require sitting or `DOCILE` mode by default. **Recruits** read from their backpack inventory.
- **Companion mode is Quiet:** Check `/effectiveinstruments bard <entity> info` or `Sneak + Use` with an empty main hand to switch back to `Automatic`.
- **Combat or work veto:** Any attack target, recent damage, fleeing/resting (Recruits), patrolling (Guards), sleeping/trading (MCA), or combat task (Touhou Maid) pauses performing.
- **Chunk / owner capacity full:** Default caps are `4` per chunk, `8` per owner, `256` server-wide.

## Reporting a problem

When reporting a bug, please include:

1. Output from `/effectiveinstruments diagnose` (and `/effectiveinstruments spells` or `/effectiveinstruments npcs diagnose <entity>` if relevant).
2. Operator output from `/effectiveinstruments data` if using custom datapacks or config overrides.
3. Your Minecraft, loader (Forge/NeoForge), Effective Instruments, instrument backend, and Iron's Spells / NPC mod versions.
4. `logs/latest.log` (or `logs/debug.log`) and your `<world>/serverconfig/effective_instruments/server.toml` if modified.
