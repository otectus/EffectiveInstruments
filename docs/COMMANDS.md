# Commands

All commands live under `/effectiveinstruments`. Player inspection, selection, and diagnostic commands require permission level `0` (available to everyone); server management and mapping commands require operator permission level `2` (or cheats enabled in single player).

## Player commands

| Command | Permission | What it does |
|---|---|---|
| `/effectiveinstruments aura` | Level `0` (all) | Shows a clickable chat list of `[Default]`, `[Off]`, and all server-allowed auras for your held or open instrument |
| `/effectiveinstruments aura <default \| off \| <aura>>` | Level `0` (all) | Selects and persists your aura choice for the held or open instrument (keyboard-free alternative to the GUI selector) |
| `/effectiveinstruments aura guide` | Level `0` (all) | Shows the active invocation policy, note domain, and learnable ordered note patterns (respecting server `hintVisibility`) for your held or open instrument |
| `/effectiveinstruments status` | Level `0` (all) | Shows your current performance phase, activation policy, backend note-identity capability, partial pattern progress (`k/N`), selection mode/reason, stationary state, and mobile state |
| `/effectiveinstruments diagnose` | Level `0` (all) | Dumps the full backend capability matrix, melodic invocation policy/seed fingerprint, aura, targeting, durability, Iron's spell scheduler/cooldown, and Immersive Melodies free-play diagnostic report |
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
| `/effectiveinstruments mapping inspect <stationary\|mobile> <instrument>` | Prints the active `default`, `allowed` list, invocation policy, note domain, resolved patterns, supplying layer, and any world operator row |
| `/effectiveinstruments mapping edit <stationary\|mobile> <instrument>` | Starts a staged edit session for `<instrument>` (preserving any existing pattern rules) and previews it |
| `/effectiveinstruments mapping default <aura>` | Sets the staged default aura (automatically placed first in `allowed`) |
| `/effectiveinstruments mapping allow <aura>` | Adds `<aura>` to the staged `allowed` list |
| `/effectiveinstruments mapping disallow <aura>` | Removes `<aura>` from the staged `allowed` list (cannot remove the current default) |
| `/effectiveinstruments mapping policy <LEGACY_ACTIVITY\|SELECTED_PATTERN\|PATTERN_SELECTS_AURA\|default>` | Sets or clears (`default` = inherit server config) the staged per-instrument activation policy |
| `/effectiveinstruments mapping fallback <REQUIRE_MANUAL_VERIFIED\|LEGACY_FALLBACK\|default>` | Sets or clears (`default` = inherit server config) the staged behavior on activity-only/autoplay paths |
| `/effectiveinstruments mapping hints <FULL\|PROGRESS_ONLY\|HIDDEN\|default>` | Sets or clears (`default` = inherit server config) the staged client pattern hint visibility |
| `/effectiveinstruments mapping latch <SESSION\|PER_INVOCATION\|default>` | Sets or clears (`default` = `SESSION`) whether a matched pattern channels for the session or authorizes a single pulse/spell commit |
| `/effectiveinstruments mapping pattern fixed <aura> <notes...>` | Assigns a fixed canonical note sequence (`2..12` space- or comma-separated tokens validated against the instrument's `NoteDomain`, e.g. `L1 M3 M5 H1 M5` or `C4 E4 G4 A4 G4`) |
| `/effectiveinstruments mapping pattern generated <aura> [length]` | Assigns a per-aura deterministically generated world-seeded pattern (`2..12` notes, defaulting to `melodicInvocation.defaultGeneratedLength`) |
| `/effectiveinstruments mapping pattern auto <on [length]\|off>` | Enables (`2..12` notes, default `melodicInvocation.defaultGeneratedLength`) or disables per-instrument `generatePatterns` for allowed auras lacking a fixed pattern |
| `/effectiveinstruments mapping pattern clear [aura\|all]` | Removes the staged pattern entry for `<aura>`, or clears all staged explicit patterns and `auto` generator rules (omitting the argument or passing `all`) |
| `/effectiveinstruments mapping preview` | Shows current vs. staged mapping + resolved patterns and runs full prefix-free/domain validation |
| `/effectiveinstruments mapping apply` | Saves the staged override to `<world>/effectiveinstruments/mapping_overrides.json` and reloads |
| `/effectiveinstruments mapping discard` | Clears your staged edit without saving |
| `/effectiveinstruments mapping remove <stationary\|mobile> <instrument>` | Deletes the world operator override for `<instrument>` and reloads |
| `/effectiveinstruments mapping undo` | Restores the previous world operator mapping state (up to `10` history entries) and reloads |
| `/effectiveinstruments mapping export <stationary\|mobile>` | Exports the tier's full effective mapping as datapack JSON (schema `2` when legacy-only, schema `3` when melodic pattern rules exist) to `<world>/effectiveinstruments/export/{instrument_map\|mobile_instrument_map}.json` |
| `/effectiveinstruments mapping seed [show\|reroll\|set <value>]` | `show` (or omitted): inspects the world pattern seed's non-reversible fingerprint & generation counter (`<world>/effectiveinstruments/pattern_seed.json`); `reroll`: atomically rerolls all generated patterns and resyncs clients; `set <value>`: sets an explicit signed 64-bit integer or `0x<hex>` seed and reloads |
