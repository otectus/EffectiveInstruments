# Getting started

Effective Instruments (`1.8.0`, supporting **Forge `1.20.1`**, **NeoForge `1.21.1`**, and **NeoForge `26.1.2`**) adds a server-authoritative **musical aura and optional melodic invocation system** to supported instrument mods. While you play notes, nearby allies receive beneficial status effects or spells — or, if you switch to an instrument's offensive aura, nearby enemies are afflicted with debuffs or combat spells.

> [!NOTE]
> Effective Instruments adds **no standalone craftable items, blocks, entities, or crafting-table recipes** of its own (it registers only the floating `effectiveinstruments:aura_note` particle). Playable instruments come from the optional instrument mods below, and instrument repairs use a vanilla anvil with existing materials.

## Requirements

Effective Instruments `1.8.0` uses network protocol **7**: both client and server must run `1.8.0` on the same Minecraft version and loader (`1.7.x` protocol `6`, `1.6.x`, and vanilla clients are refused at login, while `1.7.x` world saves upgrade seamlessly).

| Dependency | Version | Required? | Side | Purpose |
|---|---|---|---|---|
| Minecraft + Loader | Forge `1.20.1` (`47.4.0+`, Java 17) / NeoForge `1.21.1` (`21.1.194+`, Java 21) / NeoForge `26.1.2` (`26.1.2.22-beta+`, Java 25) | Yes | Client & Server | Base game & loader |
| Genshin Instruments | `5.0+` on `1.20.1` / `5.1+` on `1.21.1` (tested `5.0`, `5.1`, `5.2`; `5.2+` requires Architectury `9.2+` on `1.20.1` / `13.0+` on `1.21.1`; *not yet released for `26.1.2`*) | Optional (backend) | Client & Server | Stationary screen-based instruments (`7` instruments) |
| Even More Instruments | `6.0+` on `1.20.1` / `6.1.4+` on `1.21.1` (tested `6.1.4` & `6.2`, requires GI; *not yet released for `26.1.2`*) | Optional (requires GI) | Client & Server | `24` more stationary instruments (`8` core + `16` note-block variants) |
| Immersive Melodies | `0.6.0+` (tested `0.8.6` on `1.20.1`, `1.21.1`, `26.1.2`) | Optional (backend) | Client & Server | Mobile handheld instruments with autoplay and free-play (`11` instruments) |
| Iron's Spells 'n Spellbooks | `1.20.1-3.16.x` / `1.21.1-3.16.x` (tested `3.16.4`; *not available on `26.1.2`*) | Optional | Client & Server | Turns all `84` shipped auras into `8` native spells and supports summon bards (also requires Iron's Lib `2.4.0`, Curios, GeckoLib, Player Animator) |
| NPC & scale mods | See [Compatibility](COMPATIBILITY.md) | Optional | Server (and Client per mod) | Enables autonomous NPC bards (`8` NPC adapters + Pehkui radius scaling) |

> [!IMPORTANT]
> Install **at least one supported instrument backend** (Genshin Instruments, Immersive Melodies, or both). Without any backend installed, Effective Instruments loads cleanly, logs a startup warning, and remains inactive until a backend or third-party [API](PACK_AUTHORS.md#third-party-mod-api) mod is present.

## Controls and keybinds

Effective Instruments adds no extra global keybinds that compete with note keys. All UI controls use the mouse or `Alt`-modified keys inside an open instrument screen:

| Control | Context | Action |
|---|---|---|
| Left-click a tile | Open instrument screen (top-right selector) | Select **Default** (`D`), **Off / practice** (`∅`), or an allowed aura (`▲` support / `▼` offensive) |
| Left-click `‹` / `›` | Multi-page selector | Switch between pages when choices exceed `overlay.maxRows` |
| `Alt + Left` / `Alt + Up` | Open instrument screen | Move keyboard focus to previous choice (with narrator readout) |
| `Alt + Right` / `Alt + Down` | Open instrument screen | Move keyboard focus to next choice (with narrator readout) |
| `Alt + Enter` or `Alt + Space` | Open instrument screen | Confirm the focused choice |
| `Alt + Page Up` / `Alt + Page Down` | Open instrument screen | Change selector page |
| `/effectiveinstruments aura` | In chat (any player) | View clickable aura choices or pick `default`, `off`, or `<aura>` without using the GUI |
| `/effectiveinstruments aura guide` | In chat (any player) | View learnable ordered note patterns and note-domain hints when a server or modpack enables Melodic Aura Invocation |
| `Sneak + Use` (empty main hand) | Looking at a companion NPC holding an instrument | Cycle companion bard mode: `Automatic` → `Quiet` → `Play a phrase` → `Automatic` |

## Your first 10 minutes

![Player playing a harp in a desert clearing while pulsing a green Regeneration Soothing Hymn aura ring](/screenshots/docs/effective-instruments/soothing-hymn-aura-buff.webp "Playing supported instruments radiates visual aura rings that grant nearby Regeneration and buffs.")

1. **Confirm your backends.** Join a world and run `/effectiveinstruments diagnose`. Check the top `Backends:` line to make sure `genshin=active` and/or `immersive_melodies=active` appears as expected.
2. **Craft or equip any supported instrument.** Hover over it in your inventory: tracked instruments show an `Instrument Durability` tooltip line, their anvil repair material, and a vanilla-style durability bar along the bottom of the slot once worn.
3. **Open the instrument.**
   - **Genshin / Even More Instruments:** Right-click a handheld instrument (or interact with a placed Keyboard or Koto) to open its note screen.
   - **Immersive Melodies:** Hold an IM instrument and open its melody or free-play screen.
4. **Check the top-right Aura Selector.**
   - `D` (**Use instrument default**) follows the server's default positive aura for that instrument and is active by default on first use.
   - `∅` (**Off (practice)**) lets you play music without casting auras or spells.
   - Green-bordered `▲` tiles are **support (positive)** auras; red-bordered `▼` tiles are **offensive (negative)** auras.
   - Your choice (`Default`, `Off`, or a specific aura) is saved per instrument in the world and restored automatically next time you play.
5. **Play notes (or an ordered melodic pattern if your pack enabled it).**
   - By default (`LEGACY_ACTIVITY`), the **first qualifying note** on stationary instruments — or **autoplay / manual free-play** on Immersive Melodies — activates your chosen aura immediately.
   - If your server or modpack enabled **Melodic Aura Invocation (`1.8.0`)** on an instrument, hover a selector tile (or run `/effectiveinstruments aura guide`) to see its short ~`5`-note sequence (for example `L1 → M3 → M5 → H1 → M5` on a 3×7 grid or `C4 → E4 → G4 → A4 → G4` on Immersive Melodies free-play). Play the notes in **order** at your own pace — **there is no rhythm or tempo grading**! Select `∅` (**Off**) any time to practice freely without triggering magic. On Immersive Melodies, required patterns use **manual free-play notes** (autoplay booleans cannot prove note order).
6. **Watch the feedback.**
   - Colored musical note particles (`aura_note`) drift across your aura's radius once active.
   - A compact **performance status line** under the selector (and above the hotbar when playing an IM instrument while walking around) tells you whether you are **Waiting for notes**, **Pattern progress (`◆◆◇◇◇ 2/5 · M5` when `FULL`, or `◆◆◇◇◇ 2/5` when `PROGRESS_ONLY`)**, **Manual verified notes required for pattern invocation** (if autoplaying on a pattern-required instrument), **Active** (with affected target count), **Practising**, **Suppressed**, or **Broken**.
7. **Try offensive mode and duets.** Click the red `▼` tile on your instrument near hostile mobs to debuff them — yourself and your own tamed pets are never harmed. Play a positive aura within `8` blocks of another playing musician (player or NPC) to trigger a cosmetic **duet** chime and connecting note trail.
8. **Repair when worn.** When durability drops near `0` (you get an action-bar warning at `10%`), repair the instrument on a vanilla anvil using its listed material or by combining two copies of the same instrument. See [Durability and repair](DURABILITY_AND_REPAIR.md).

## Next steps

- Learn how tiers, targeting rules, and all 84 presets work in [Instruments and auras](INSTRUMENTS_AND_AURAS.md).
- Using Iron's Spells 'n Spellbooks? See [Iron's Spells integration](IRONS_SPELLS.md).
- Want recruits, maids, dogs, or villagers to play music for you? See [NPC bards](NPC_BARDS.md).
