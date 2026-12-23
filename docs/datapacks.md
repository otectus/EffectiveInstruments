# Customize Effective Instruments with a datapack

This guide targets **Minecraft Java Edition 1.20.1 on Forge**. Use the published Effective Instruments 1.6.0 build from [CurseForge](https://www.curseforge.com/minecraft/mc-mods/effective-instruments/files/8387034) or [Modrinth](https://modrinth.com/mod/effective-instruments/version/rpfhGgM2). The separate NPC compatibility build from GitHub's 1.6.0 source reads aura presets, mappings and durability from `config/effective_instruments/`. If you built that variant yourself, use the [config workflow](../README.md#configuration) or install the published jar to follow this guide.

- [Install and reload a pack](#install-and-reload-a-pack)
- [Edit a shipped aura](#edit-a-shipped-aura)
- [Add an aura and map it to instruments](#add-an-aura-and-map-it-to-instruments)
- [Adjust durability and anvil repair](#adjust-durability-and-anvil-repair)
- [Resolve conflicts and troubleshoot](#resolve-conflicts-and-troubleshoot)
- [Use 1.7.0 datapack features](#use-170-datapack-features)

## Install and reload a pack

1. Use Genshin Instruments for the stationary example, Immersive Melodies for the mobile example, or both. Even More Instruments adds more stationary instruments and uses the same stationary mapping folder.
2. Create a folder called `trail_songs` inside your world's `datapacks/` folder. In singleplayer that is `saves/<world>/datapacks/` inside the game instance. On a dedicated server use `<level-name>/datapacks/` in the server directory. To add a pack when creating a world, use the world's **Data Packs** screen.
3. Save this as `trail_songs/pack.mcmeta` using a plain-text editor and UTF-8. Check that the editor kept the filename `pack.mcmeta`.

```json
{
  "pack": {
    "pack_format": 15,
    "description": "Trail Songs for Effective Instruments"
  }
}
```

The complete example in this guide uses the following files. Create only the files for the changes you want. Start with the stationary preset and mapping if you want to try a new aura immediately.

```text
trail_songs/
├── pack.mcmeta
└── data/
    └── trail_songs/
        └── effectiveinstruments/
            └── aura/
                ├── presets/
                │   ├── zephyrs_blessing.json
                │   └── trail_songs_ember_ward.json
                ├── instrument_map/
                │   └── lyre.json
                ├── mobile_instrument_map/
                │   └── flute.json
                └── durability/
                    └── lyre.json
```

The first `trail_songs` is the pack folder. The second is your data namespace. Keep the loader path `effectiveinstruments/aura` exactly as shown. Use lowercase file and folder names, and standard JSON with quoted keys and no trailing commas or inline comments.

After adding the files, run `/datapack list enabled` as an operator or from the server console. If the pack is missing, use `/datapack list available` and enable it with `/datapack enable "file/trail_songs"` if listed. Use tab completion for the actual pack ID, especially if you installed a ZIP. After editing an enabled pack, run `/effectiveinstruments reload` on published 1.6.0 to reload server data and send the aura data to connected players. Vanilla `/reload` also rereads the data. On 1.7.0, either command updates the server and connected clients.

In multiplayer, install the datapack on the **server world**. Players need matching versions of the mods for the instruments they use. If you add custom textures or translations, distribute the companion resource pack to clients as well.

## Edit a shipped aura

Open the published mod jar as a ZIP archive and browse `data/effectiveinstruments/effectiveinstruments/aura/`. The `presets/` folder contains the shipped preset JSON. The two map files list item IDs and the actual preset IDs that each instrument uses. You can also enable advanced tooltips with **F3 + H** and hover over an instrument to find its item ID.

Copy the entire `presets/zephyrs_blessing.json` file from the jar to the example pack's `presets/` folder. Keep its filename so existing mappings still find it. For example, replace its contents with this shorter-range Speed II version.

```json
{
  "schemaVersion": 2,
  "displayName": "Zephyr's Blessing",
  "description": "Quickens the step of nearby allies.",
  "color": "7FDBCA",
  "durationTicks": 100,
  "radius": 8,
  "sortOrder": 0,
  "effects": [
    { "effect": "minecraft:speed", "amplifier": 1 }
  ],
  "icon": "effectiveinstruments:textures/gui/aura_zephyrs_blessing.png",
  "iconSelected": "effectiveinstruments:textures/gui/aura_zephyrs_blessing_selected.png"
}
```

A preset is replaced as a whole. Include every field you want to keep from the original. To disable a preset globally, copy it with the same ID and set `"enabled": false`, retaining its valid effects. If it was an instrument's default, update that instrument's mapping to a usable default. To remove a choice from one instrument, edit its mapping instead.

### Preset fields

| Field | Meaning |
| --- | --- |
| `schemaVersion` | Use `2` for potion-effect presets on Forge 1.6.0 and 1.7.0. Omission uses the legacy schema. |
| `displayName`, `description` | Selector label and tooltip. Use plain strings or Minecraft text components such as `{"translate":"aura.trail_songs.ember_ward"}`. The defaults are the filename ID and an empty description. |
| `color` | Six hex digits as a string, such as `"E88C49"`. Sets the aura color. Defaults to white. |
| `enabled` | Defaults to `true`. Set to `false` to disable the aura wherever the ID is used. |
| `durationTicks` | Potion effect duration per application. Defaults to 160 and is clamped to 20–6000. At 20 ticks per second, 100 ticks is 5 seconds. Play window, refresh rate and cleanup also affect how long an aura is active. |
| `radius` | In blocks, 1–64. Mobile range is capped at 32. Use `-1` or omit it to use the server default for the tier. |
| `effects` | An array with at least one valid effect. Each `effect` is a registered ID such as `minecraft:fire_resistance`. Modded effects require the mod that registers them. `amplifier` is zero-based and clamped to 0–4. Use `0` for level I and `1` for level II. |
| `tiers` | A list containing `"stationary"`, `"mobile"`, or both. Omitting it gives stationary only. A mapping needs a preset that supports its tier. |
| `polarity` | `"positive"` (default) or `"negative"`. Determines which server targeting rules apply. The potion effect itself does not set the polarity. |
| `showInSelector` | Defaults to true for stationary presets. Set it explicitly for custom presets you want players to see. An explicitly mapped mobile preset can appear even with this field set to false. |
| `sortOrder` | Integer selector ordering hint. Lower values sort first where the UI sorts presets. Defaults to 100. |
| `icon`, `iconSelected` | Optional normal and selected PNG texture IDs. Reuse shipped IDs, or point to textures supplied by a resource pack. Omit them to use the selector's fallback. |

For custom artwork, `"icon": "trail_songs:textures/gui/ember_ward.png"` refers to `assets/trail_songs/textures/gui/ember_ward.png` in the resource pack. Translation keys go in a language file such as `assets/trail_songs/lang/en_us.json`. Test the pack with and without your resource pack if you plan to distribute them separately.

## Add an aura and map it to instruments

Save this as `data/trail_songs/effectiveinstruments/aura/presets/trail_songs_ember_ward.json`. The mapping ID is **`trail_songs_ember_ward`**. Use the filename stem with lowercase ASCII letters, digits and underscores. Keep it at most 64 characters. Preset IDs share a single pool across namespaces, so prefix new IDs with your pack name.

```json
{
  "schemaVersion": 2,
  "displayName": "Ember Ward",
  "description": "Grants Fire Resistance in a small area.",
  "color": "E88C49",
  "durationTicks": 100,
  "radius": 6,
  "tiers": ["stationary", "mobile"],
  "polarity": "positive",
  "showInSelector": true,
  "effects": [
    { "effect": "minecraft:fire_resistance", "amplifier": 0 }
  ]
}
```

Save this as `data/trail_songs/effectiveinstruments/aura/instrument_map/lyre.json`. It makes Ember Ward the Windsong Lyre's default and keeps both shipped choices.

```json
{
  "schemaVersion": 2,
  "genshinstrument:windsong_lyre": {
    "default": "trail_songs_ember_ward",
    "allowed": ["trail_songs_ember_ward", "zephyrs_blessing", "zephyrs_wrath"]
  }
}
```

For Immersive Melodies, save this as `data/trail_songs/effectiveinstruments/aura/mobile_instrument_map/flute.json`. This time the shipped aura remains the default and Ember Ward is an additional choice.

```json
{
  "schemaVersion": 2,
  "immersive_melodies:flute": {
    "default": "windstep_mobile",
    "allowed": ["windstep_mobile", "gale_shock_mobile", "trail_songs_ember_ward"]
  }
}
```

Each top-level item ID replaces that instrument's entire row. Include any existing choices you want to keep. `default` names the aura used when the player follows the instrument default and is included automatically in the allowed set. The shorthand `"genshinstrument:windsong_lyre": "trail_songs_ember_ward"` also sets a default. Published 1.6.0 can add an offensive counterpart in memory, including to shorthand rows. To suppress an automatically added preset globally in that version, disable the preset itself. In 1.7.0 explicit datapack allow-lists stay as written.

A new offensive aura uses the same format. Duplicate the Ember Ward file with a new ID such as `trail_songs_ember_chill`, change `polarity` to `"negative"`, use `minecraft:slowness` as its effect, and edit the name, description and color. Add the new ID to `allowed` for the instruments that should offer it. Check the server's offensive targeting and test near both intended targets and bystanders. The published 1.6.0 broad offensive profile can include neutral and passive mobs. For hostile-only testing, set `includeAllNonPets = false` under `[offensiveTargeting]`, enable `includeHostileMobs` and turn off the other category switches.

You can add a row for another instrument handled by a supported playback backend. Use the exact item ID in the map for the tier that handles it and confirm its input actually causes an aura. Published 1.6.0 offers eligible stationary presets on unmapped stationary instruments, while mobile instruments need a row. In 1.7.0 an unmapped playable instrument has no default and the player can choose from enabled, visible presets for its tier. Support for a new playback backend or a new registered item or effect requires a mod.

## Adjust durability and anvil repair

Save this as `data/trail_songs/effectiveinstruments/aura/durability/lyre.json`. The durability table groups rows inside `instruments`, with each row keyed by item ID.

```json
{
  "schemaVersion": 1,
  "instruments": {
    "genshinstrument:windsong_lyre": {
      "maxDurability": 1600,
      "repairMaterial": "minecraft:string",
      "repairPerUnit": 320
    }
  }
}
```

- `maxDurability` sets the full durability for the item. Use a positive integer. Omission uses the server default.
- `repairMaterial` is a registered item ID. Use `""` to disable repairs with a material.
- `repairPerUnit` is durability restored per material consumed at an anvil. Use a positive integer up to the maximum. If omitted, it defaults to one fifth of the maximum, rounded down with a minimum of 1.

Reload, hold the lyre and run `/effectiveinstruments durability get` as an operator. The maximum should read 1600. Test wear in Survival, since Creative is immune by default. Then repair a worn lyre in an anvil using string and check the resulting durability. Repeat with an existing instrument if you are updating a pack already in use, since current wear is stored on the stack.

## Resolve conflicts and troubleshoot

### Load order

1. For the **same namespace and file path**, Minecraft uses the higher-priority pack's entire file. Put your change in your own namespace to add or replace individual mapping or durability rows without shadowing the entire shipped file.
2. For **different files** that define the same preset ID or instrument row, EI reads the `effectiveinstruments` namespace first and then the other namespaces and paths in alphabetical order. The later valid definition normally wins. Coordinate collisions between packs in one file or put the intended winner at a later path. Changing Minecraft pack priority alone does not reorder different file paths.
3. If `general.allowConfigOverrides` is true, the instance's `config/effective_instruments/auras/*.json`, `instrument_auras.json`, `mobile_instrument_auras.json`, and `instrument_durability.json` can override pack data. Old generated config can mask a change on published 1.6.0. Back up the conflicting JSON and move it out of the override location, or set `allowConfigOverrides = false` under `[general]` in the world's `serverconfig/effective_instruments/server.toml` then restart and reload if the old values still appear. Keep deliberate server-specific changes in mind before turning off the entire layer.
4. On 1.7.0, world-scoped operator mapping edits take priority over both packs and config. See the [mapping tools](#inspect-and-export-mappings).

### Check a change in game

- **The pack is missing.** Check `/datapack list`, its location under the active world's `datapacks/`, `pack.mcmeta` and the pack format. If you zipped it, `pack.mcmeta` and `data/` should be at the ZIP root.
- **The pack is enabled, but the old value wins.** Verify the jar, the full path and exact ID, then isolate competing datapacks and config overrides. Read `logs/latest.log` on the server right after reloading and look for the preset ID, item ID or file name. Counts confirm files were read but cannot tell you which row won on published 1.6.0.
- **A preset is missing from the selector.** Reopen the instrument after reload. Check that the aura is enabled, supports the correct tier, is visible for stationary play and is allowed by that instrument's effective mapping. Test the shipped instrument first before substituting a custom item.
- **An aura is visible but does not apply.** Select the desired aura, or test with it as the mapping default. Play several notes on the lyre or start a melody on the flute. Run `/effectiveinstruments diagnose` as the player holding it and check the backend, configured enable switches, note activity and durability. Test Ember Ward by checking for Fire Resistance in your status effects while playing. Published 1.6.0 has a mobile selection timing issue, so use the mapping's default when testing the mobile preset if changing the selection does not take effect.
- **The wrong targets are affected.** Check `polarity`, the tier's radius and the targeting profile in the world's `server.toml`. Test at least one intended target, one excluded target and one target outside the radius.
- **You need to undo the pack.** Disable it with `/datapack disable "file/trail_songs"` (use your actual ID) and reload. Restore any separately edited config from its backup. When distributing an update, keep IDs stable so existing mappings and saved selections can still resolve them.

For distribution, ZIP `pack.mcmeta` and `data/` together. Tell players the required Minecraft version, loader, Effective Instruments build, instrument and effect mods, and any companion resource pack. Install the ZIP in a test world with the same mod list and run the checks above before sharing it.

## Use 1.7.0 datapack features

This section applies to builds that identify themselves as **Effective Instruments 1.7.0**. The examples above still work. Untouched generated config defaults defer to the datapack in this version, while edited overrides can still win.

### Inspect and export mappings

- Run `/effectiveinstruments data` as an operator for loaded file counts and reload problems.
- Run `/effectiveinstruments mapping inspect stationary genshinstrument:windsong_lyre` or `/effectiveinstruments mapping inspect mobile immersive_melodies:flute` to see the effective default, allowed list and source. If an operator edit shadows the pack, remove just that override with `/effectiveinstruments mapping remove stationary genshinstrument:windsong_lyre`, or revert the latest world edit with `/effectiveinstruments mapping undo`. Set `general.allowOperatorMappingEdits = false` to ignore the world's stored edits without deleting them.
- Run `/effectiveinstruments mapping export stationary` or `/effectiveinstruments mapping export mobile` to export the effective table. Find it under `<world>/effectiveinstruments/export/`. Copy it into the corresponding pack folder and retain just the rows you want the pack to manage. Any new aura IDs in an export need their own preset files in the pack.
- For player-side testing, hold the instrument and run `/effectiveinstruments aura` to see the choices, `/effectiveinstruments aura default` to test the mapping default, or `/effectiveinstruments status` to inspect the active performance.

### Tag instruments and entities

To opt an already registered item into EI durability, use a vanilla item tag at `data/effectiveinstruments/tags/items/instruments.json` (the namespace `effective_instruments` also works in 1.7.0). A durability row can set explicit values for the item. For example, this tag entry is optional when the Lyre's mod is absent.

```json
{
  "replace": false,
  "values": [
    { "id": "genshinstrument:windsong_lyre", "required": false }
  ]
}
```

To exclude bats from aura targeting, put the following in `data/effective_instruments/tags/entity_types/ignore.json`.

```json
{
  "replace": false,
  "values": ["minecraft:bat"]
}
```

Use `replace: false` to add to the tag. `replace: true` replaces lower-priority values for that tag ID. Entity tags are read in both the `effective_instruments` and `effectiveinstruments` namespaces in 1.7.0. Use an optional entry with `"required": false` for an entity from a mod that may be absent.

| Entity tag | Use |
| --- | --- |
| `ignore` | Exclude these entity types from aura targeting. |
| `always_buff`, `always_debuff` | Classify them as own pets or as hostiles, respectively. The active target policy still applies. |
| `treat_as_villager`, `treat_as_iron_golem` | Use the villager or iron golem targeting category. |
| `force_performer`, `never_performer` | Admit an eligible mob holding a playable instrument, or veto performance. The veto wins. |
| `player_proxy_owner` | Treat the entity as a proxy for its resolved player owner. |
| `enemy_bard` | Enable hostile musician behavior for that type when `npcs.enemyBards` is enabled and the mob has a playable instrument. |

Test performer tags with a newly spawned entity or have the entity rejoin the level so its performance goal can be installed. NPC settings, equipment and owner requirements still govern when the mob can play. The [NPC compatibility guide](npc-compat.md) covers supported NPCs in the GitHub 1.6.0 source build. That source build has a smaller tag feature set and reads tags in the `effectiveinstruments` namespace. The published 1.6.0 jar has the player aura datapack loader without these NPC integrations.

### Add an Iron's Spells aura

With a compatible Iron's Spells 'n Spellbooks provider active (tested with `1.20.1-3.16.3`), 1.7.0 can resolve eligible shipped defaults to native spells. The server's `[ironsSpellbooks]` settings `providerMode` and `replaceBuiltInDefaults` control that conversion. To keep a customized shipped aura on potion effects, set `"schemaVersion": 3` and `"provider": "legacy"` in its preset.

For a custom spell aura, save the following as `data/trail_songs/effectiveinstruments/aura/presets/trail_songs_sanctuary.json`, then add `trail_songs_sanctuary` to the lyre's allowed list.

```json
{
  "schemaVersion": 3,
  "displayName": "Sanctuary Song",
  "description": "Creates a healing circle around the musician.",
  "tiers": ["stationary"],
  "polarity": "positive",
  "action": {
    "type": "irons_spell",
    "spell": "irons_spellbooks:healing_circle",
    "spellLevel": 1,
    "placement": "PERFORMER_GROUND",
    "minimumIntervalTicks": 100
  }
}
```

Use a spell action or potion effects in each preset. `spellLevel` accepts 1–100 and is limited at cast time by the spell's own level range. `minimumIntervalTicks` accepts 0–72000 and can lengthen the time between casts. The native cooldown still applies. Omit `placement` to use the adapter's default, or use the value in the table. Prefix each spell ID below with `irons_spellbooks:`.

| Polarity | Placement | Spell paths |
| --- | --- | --- |
| `positive` | `PERFORMER_GROUND` | `healing_circle` |
| `positive` | `PERFORMER` | `fortify`, `cleanse` |
| `negative` | `PERFORMER_GROUND` | `earthquake`, `poison_splash` |
| `negative` | `PERFORMER` | `frostwave`, `heat_surge`, `shockwave` |

Run `/effectiveinstruments spells` for provider status and `/effectiveinstruments spells list` for resolved presets and any unavailable reasons. Test by selecting the aura and playing through its warmup. Spell-only presets require an available provider and have no potion-effect fallback.
