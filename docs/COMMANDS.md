# Commands

All commands live under `/effectiveinstruments`. Player inspection, selection, and diagnostic commands require permission level `0` (available to everyone); server management and mapping commands require operator permission level `2` (or cheats enabled in single player).

## Player commands

| Command | Permission | What it does |
|---|---|---|
| `/effectiveinstruments aura` | Level `0` (all) | Shows a clickable chat list of `[Default]`, `[Off]`, and all server-allowed auras for your held or open instrument |
| `/effectiveinstruments aura <default \| off \| <aura>>` | Level `0` (all) | Selects and persists your aura choice for the held or open instrument (keyboard-free alternative to the GUI selector) |
| `/effectiveinstruments status` | Level `0` (all) | Shows your current performance phase, note progress, selection mode/reason, stationary state, and mobile state |
| `/effectiveinstruments diagnose` | Level `0` (all) | Dumps the full aura, targeting, durability, Iron's spell scheduler/cooldown, and Immersive Melodies free-play diagnostic report |
| `/effectiveinstruments spells` | Level `0` (all) | Shows Iron's spell provider status, `providerMode`, `resourceMode`, and catalog replacement/customization counts |
| `/effectiveinstruments spells list [page]` | Level `0` (all) | Pages through every aura (`10` per page, `page` `1–100`) with its resolved action, availability, and explanation |
| `/effectiveinstruments npcs adapters` | Level `0` (all) | Lists active NPC compat adapters, enabled/performer states, tag-driven performers, reserved keys, and capacity usage |
| `/effectiveinstruments npcs list [radius] [all]` | Level `0` (all) | Lists wrappable NPC performers within `radius` blocks (default `16`, range `1–128`); `all` includes `[target]`-only entities |
| `/effectiveinstruments npcs diagnose <entity>` | Level `0` (all) | Inspects one entity's adapter, tier, admission, playing state, last inhibition, companion mode, owner, spell status, or target classification |
| `/effectiveinstruments help` | Level `0` (all) | Prints data paths, command summary, and current `debugMode` state |

## Companion bard commands

Requires `npcs.companionControls = true` (default). Owners can control their own NPCs; **ownerless NPCs and any NPC owned by someone else require operator level `2`**.

| Command | Permission | What it does |
|---|---|---|
| `/effectiveinstruments bard <entity> [info]` | Level `0` (read) | Shows the NPC's companion mode (`automatic` / `quiet`), last inhibition reason, and stored per-instrument aura choices |
| `/effectiveinstruments bard <entity> mode <automatic \| quiet>` | Owner or OP (`2`) | Sets whether the companion plays autonomously when idle (`automatic`) or stays silent (`quiet`) |
| `/effectiveinstruments bard <entity> play` | Owner or OP (`2`) | Requests one immediate musical phrase (honored within ~`10s` when equipment, vetoes, cooldown, and caps allow) |
| `/effectiveinstruments bard <entity> aura <default \| off \| <aura>>` | Owner or OP (`2`) | Sets the aura choice for the NPC's currently held playable instrument |

## Operator commands

All commands below require **operator permission level `2`**.

| Command | Arguments | What it does |
|---|---|---|
| `/effectiveinstruments status <player>` | Target player | Shows another player's stationary and mobile performance status |
| `/effectiveinstruments reload` | — | Strictly rebuilds presets, mappings, durability, entity classification, and spell catalog; rejects broken reloads while keeping the last valid snapshot |
| `/effectiveinstruments data` | — | Reports data revision, datapack file counts, config/operator layer flags, loaded row counts, and any problems/notes/skips |
| `/effectiveinstruments durability get` | — | Displays `current/max` durability of the held tracked instrument (checks main hand, then off-hand) |
| `/effectiveinstruments durability set <value>` | Integer `>= 0` | Sets the held tracked instrument's durability (clamped to `[0, max]`) |
| `/effectiveinstruments durability repair` | — | Restores the held tracked instrument to full durability |
| `/effectiveinstruments reset-mappings [stationary\|mobile] [preview\|confirm\|restore]` | Optional tier & action (defaults: `stationary preview`) | `preview` diffs the config override file (`instrument_auras.json` or `mobile_instrument_auras.json`) against datapacks; `confirm` moves it to a `.bak-*` backup and reloads; `restore` restores the newest backup |

### In-game mapping editor (`/effectiveinstruments mapping`)

Requires permission level `2` and `general.allowOperatorMappingEdits = true` (default). Edits save per world in `<world>/effectiveinstruments/mapping_overrides.json` and sit above datapacks and config overrides.

| Subcommand | What it does |
|---|---|
| `/effectiveinstruments mapping inspect <stationary\|mobile> <instrument>` | Prints the active `default`, `allowed` list, supplying layer, and any world operator row |
| `/effectiveinstruments mapping edit <stationary\|mobile> <instrument>` | Starts a staged edit session for `<instrument>` and previews it |
| `/effectiveinstruments mapping default <aura>` | Sets the staged default aura (automatically placed first in `allowed`) |
| `/effectiveinstruments mapping allow <aura>` | Adds `<aura>` to the staged `allowed` list |
| `/effectiveinstruments mapping disallow <aura>` | Removes `<aura>` from the staged `allowed` list (cannot remove the current default) |
| `/effectiveinstruments mapping preview` | Shows current vs. staged mapping and runs full validation |
| `/effectiveinstruments mapping apply` | Saves the staged override to `<world>/effectiveinstruments/mapping_overrides.json` and reloads |
| `/effectiveinstruments mapping discard` | Clears your staged edit without saving |
| `/effectiveinstruments mapping remove <stationary\|mobile> <instrument>` | Deletes the world operator override for `<instrument>` and reloads |
| `/effectiveinstruments mapping undo` | Restores the previous world operator mapping state (up to `10` history entries) and reloads |
| `/effectiveinstruments mapping export <stationary\|mobile>` | Exports the tier's full effective mapping as schema-2 datapack JSON to `<world>/effectiveinstruments/export/{instrument_map\|mobile_instrument_map}.json` |
