# Iron's Spells 'n Spellbooks integration

When a supported [Iron's Spells 'n Spellbooks](https://www.curseforge.com/minecraft/mc-mods/irons-spells-n-spellbooks) release is installed alongside Effective Instruments (`1.7.0+`), every untouched shipped instrument aura is replaced **in memory** by a native Iron's spell. Your music acts as the casting focus, the spell runs Iron's own visuals and mechanics, and Effective Instruments enforces who the spell reaches.

Nothing on disk is rewritten. Removing Iron's, setting `ironsSpellbooks.providerMode = "LEGACY"`, or editing a preset's gameplay fields keeps or restores the classic potion-effect auras.

## Tested versions and requirements

Iron's Spells integration is **optional** and must be installed on **both client and server** when used (available on **Forge 1.20.1** and **NeoForge 1.21.1**; Iron's Spells has no NeoForge `26.1.2` release).

- **Supported Iron's API family:** `1.20.1-3.16.x` and `1.21.1-3.16.x` (tested on `1.20.1-3.16.4` CurseForge `9702213` — backward-compatible with `3.16.3` — and `1.21.1-3.16.4` CurseForge `9702219`).
- **Required runtime stacks for `3.16.4`:**
  - **Forge `1.20.1`:** Forge `47.4.0+` (tested `47.4.29`), Iron's Lib (`1.20.1-2.4.0`), Curios (`5.14.1+1.20.1`), GeckoLib (`4.8.6`), and Player Animator (`1.0.2-rc1+1.20`).
  - **NeoForge `1.21.1`:** NeoForge `21.1.194+` (tested `21.1.268`), Iron's Lib (`1.21.1-2.4.0`), Curios (`9.6.1+1.21.1`), GeckoLib (`4.9.6`), and Player Animator (`2.0.4+1.21.1`).
- **Version safety gate:** Before any target class is transformed, `IronsHookPlugin` checks the Iron's version family and verifies every pinned method/call-site signature inside the Iron's jar. If a different Iron's release (such as `3.4.x` or `3.15.x`) fails verification, all gameplay spell hooks are skipped cleanly and `AUTO` mode falls back to legacy potion auras (while keeping Iron's summon bard adapter active where supported).

## The 8 curated spells

All 84 shipped auras resolve to one of eight reviewed area spells at spell level `1` by default. Custom presets can also invoke any of these eight spells using [Aura JSON schema v3](PACK_AUTHORS.md#aura-preset-schema-v3). Spells without a reviewed adapter cannot be auto-cast.

| Spell (`id`) | Polarity | Kind / Duration | Native max area | What EI lets through |
|---|---|---|---|---|
| **Healing Circle** (`irons_spellbooks:healing_circle`) | Support | Ground field (`10s`) | `5` blocks | Healing pulses for admitted allies; stays where cast |
| **Fortify** (`irons_spellbooks:fortify`) | Support | Instant | Native Fortify radius | Native Fortify absorption shield on admitted allies |
| **Cleanse** (`irons_spellbooks:cleanse`) | Support | Instant | `3`-block box | Removes harmful effects (`cleanse_immune` respected); only commits if an admitted ally has a removable debuff |
| **Frostwave** (`irons_spellbooks:frostwave`) | Offensive | Instant wave (LOS) | `6 + 0.75 × level` | Applies Chilled and frost particles to admitted foes |
| **Heat Surge** (`irons_spellbooks:heat_surge`) | Offensive | Instant wave (LOS) | `6 + 0.5 × level` | Applies Rend and ignites admitted targets (never sets blocks on fire) |
| **Shockwave** (`irons_spellbooks:shockwave`) | Offensive | Instant wave (LOS) | `8 + level` | Lightning damage; creepers are **not** charged unless `allowMobTransformations = true` |
| **Earthquake** (`irons_spellbooks:earthquake`) | Offensive | Ground field (`12s`) | `4 + 4 × spellPower` | Damage, Slowness, and knock-up; tremor visuals never alter blocks |
| **Poison Splash** (`irons_spellbooks:poison_splash`) | Offensive | Ground splash + child cloud (`6 + 100 + 40 × level` ticks) | `2` blocks (cloud) | Splash damage + Poison; lingering `PoisonCloud` filters later entrants on every tick |

> [!NOTE]
> Effective Instruments can only **shrink** a spell's native radius (using preset `radius`, `mobileRadiusMultiplier` / `mobileTier.defaultRadius`, `npcs.performerAuraRadiusMultiplier`, and Pehkui scaling). It never enlarges a spell beyond Iron's native reach.

## How musical spellcasting works

1. **Activity input & optional melodic authorization (`1.8.0+`):** Stationary note taps/attacks (chords in the same tick count once) or verified Immersive Melodies playback (autoplay or server-received free-play notes) drive the scheduler. When an instrument opts into `SELECTED_PATTERN` or `PATTERN_SELECTS_AURA`, completing the required note sequence authorizes entry into warmup (`SESSION` latch sustains normal warmup/cooldown casts while notes continue; `PER_INVOCATION` requires re-playing the sequence for each committed cast) — partial notes never start warmup, and repeating a pattern never casts instantaneously, queues multiple casts, or bypasses shared spell cooldowns or mana checks. Opening an instrument without playing never casts.
2. **Warmup:** Music must remain active for `max(minimumPerformanceWarmupTicks [20], spell.getEffectiveCastTime)` ticks before the first commit.
3. **Commit budget:** Up to `maxSpellCommitsPerLevelTick` (default `8`) musical casts commit per dimension per tick, ordered fairly by wait time. Over-budget casts wait for the next tick without replaying bursts after lag.
4. **Cooldowns:** After committing, the performer waits out the longest of:
   - Tier minimum interval (`stationaryMinimumCastIntervalTicks = 100`, `mobileMinimumCastIntervalTicks = 160`)
   - Preset `minimumIntervalTicks`
   - The spell's native effective cooldown (stored in `<world>/data/effectiveinstruments_spell_cooldowns.dat` on overworld game time).
   With `respectSharedSpellCooldowns = true` (default), player casts check and start the same native cooldown shared with your spellbook. Closing/reopening, swapping instruments or aliases, relogging, or `/effectiveinstruments reload` never bypasses cooldowns.
5. **Resource cost:**
   - `resourceMode = "INSTRUMENT"` *(default)*: casts consume only normal instrument durability per note/pulse.
   - `resourceMode = "MANA_AND_INSTRUMENT"`: player performers also pay the spell's native mana cost once per committed cast (insufficient mana stops the cast without charging). NPC performers never consume mana or drain their owner's mana.
6. **Events and scratch cast state:** Player casts fire Iron's `SpellPreCastEvent` and `SpellOnCastEvent` (`CastSource.NONE`) using per-cast scratch `MagicData` so an ordinary spellbook cast in progress is deferred rather than interrupted. NPC casts fire EI's cancelable `PerformanceSpellCastEvent` (`CastSource.MOB`).

## Targeting, fields, and cleanup

- **Offensive protection:** EI filters every wave, instant AOE, and field pulse before damage or debuffs land. Offensive spells never hit yourself, your owner (for NPCs), your own pets/summons, scoreboard teammates with friendly fire off, other players/pets while PvP is off, `#effective_instruments:ignore` entities, or summons whose owner cannot be resolved.
- **Persistent fields:** `Healing Circle`, `Earthquake`, and `Poison Splash` spawn Iron's entities tagged with EI provenance and capped per performer (`maxActiveFieldFamiliesPerPerformer = 1`, `maxOwnedSpellEntitiesPerPerformer = 4`). Fields remain where cast (`PERFORMER_GROUND`) and are removed cleanly if you stop playing, close the instrument, break the instrument, die, log out, change dimensions, or reload/stop the server. Any EI-tagged field entity reloaded from disk is discarded automatically.
- **Status effect persistence:** Native effects already placed on targets (such as Fortify absorption or Chilled) remain until their native duration ends.
- **Client visuals:** Your client `particlesMode` and `reducedMotion` preferences filter `MagicManager.spawnParticles` and Earthquake camera shake for EI-originated casts (late joiners arriving mid-Earthquake and purely client-side ambient field particles still follow Iron's native visuals).

## Complete 84-aura spell mapping

### Stationary tier — Genshin Instruments & Even More Instruments (31 instruments)

| Instrument (`id`) | Positive aura → Spell | Offensive aura → Spell |
|---|---|---|
| `genshinstrument:windsong_lyre` | `zephyrs_blessing` → Healing Circle | `zephyrs_wrath` → Frostwave |
| `genshinstrument:vintage_lyre` | `echoes_of_antiquity` → Healing Circle | `echoes_of_decay` → Poison Splash |
| `genshinstrument:floral_zither` | `bloom_veil` → Fortify | `withering_bloom` → Poison Splash |
| `genshinstrument:glorious_drum` | `warcry_cadence` → Fortify | `battle_fanfare` → Shockwave |
| `genshinstrument:nightwind_horn` | `moonlit_passage` → Cleanse | `ebon_dirge` → Frostwave |
| `genshinstrument:ukulele` | `sunkissed_serenade` → Cleanse | `mischief_melody` → Heat Surge |
| `genshinstrument:djem_djem_drum` | `rhythm_of_the_earth` → Fortify | `earth_tremor` → Earthquake |
| `evenmoreinstruments:guitar` | `wanderers_anthem` → Healing Circle | `storm_drifter` → Shockwave |
| `evenmoreinstruments:keyboard` | `harmonic_resonance` → Healing Circle | `discordant_chord` → Shockwave |
| `evenmoreinstruments:koto` | `tranquil_current` → Cleanse | `fathomless_pull` → Frostwave |
| `evenmoreinstruments:pipa` | `silk_road_vigor` → Fortify | `winds_of_war` → Heat Surge |
| `evenmoreinstruments:saxophone` | `smoky_allure` → Healing Circle | `bleeding_note` → Heat Surge |
| `evenmoreinstruments:shamisen` | `ghost_flame` → Cleanse | `spectral_wail` → Heat Surge |
| `evenmoreinstruments:trombone` | `bulwark_fanfare` → Fortify | `obsidian_blast` → Shockwave |
| `evenmoreinstruments:violin` | `heartstring_aria` → Healing Circle | `dirge_of_grief` → Frostwave |
| `evenmoreinstruments:harp_note_block_instrument` | `skyward_zephyr` → Healing Circle | `skyward_blight` → Frostwave |
| `evenmoreinstruments:bass_note_block_instrument` | `rumbling_anthem` → Fortify | `rumbling_curse` → Earthquake |
| `evenmoreinstruments:basedrum_note_block_instrument` | `thunderous_cadence` → Fortify | `thunderous_dirge` → Shockwave |
| `evenmoreinstruments:snare_note_block_instrument` | `drumline_vigor` → Fortify | `drumline_blight` → Heat Surge |
| `evenmoreinstruments:hat_note_block_instrument` | `artisan_tempo` → Cleanse | `artisan_curse` → Frostwave |
| `evenmoreinstruments:bell_note_block_instrument` | `chiming_revival` → Cleanse | `tolling_entropy` → Shockwave |
| `evenmoreinstruments:chime_note_block_instrument` | `starlit_grace` → Healing Circle | `starlit_malice` → Frostwave |
| `evenmoreinstruments:flute_note_block_instrument` | `fleetfoot_lilt` → Healing Circle | `fleetfoot_fall` → Frostwave |
| `evenmoreinstruments:guitar_note_block_instrument` | `troubadour_march` → Healing Circle | `troubadour_dirge` → Heat Surge |
| `evenmoreinstruments:xylophone_note_block_instrument` | `craftwork_rondo` → Cleanse | `craftwork_rot` → Poison Splash |
| `evenmoreinstruments:iron_xylophone_note_block_instrument` | `ironwright_anthem` → Fortify | `ironwright_curse` → Shockwave |
| `evenmoreinstruments:cow_bell_note_block_instrument` | `pasture_serenade` → Cleanse | `pasture_rot` → Poison Splash |
| `evenmoreinstruments:didgeridoo_note_block_instrument` | `hearthlight_drone` → Fortify | `hearthshade_dirge` → Earthquake |
| `evenmoreinstruments:bit_note_block_instrument` | `pixel_pulse` → Cleanse | `pixel_rot` → Shockwave |
| `evenmoreinstruments:banjo_note_block_instrument` | `wayfinders_reel` → Healing Circle | `wayfinders_lament` → Heat Surge |
| `evenmoreinstruments:pling_note_block_instrument` | `bellwether_toll` → Cleanse | `bellwether_rot` → Frostwave |

### Mobile tier — Immersive Melodies (11 instruments)

| Instrument (`id`) | Positive aura → Spell | Offensive aura → Spell |
|---|---|---|
| `immersive_melodies:flute` | `windstep_mobile` → Healing Circle | `gale_shock_mobile` → Frostwave |
| `immersive_melodies:lute` | `traveler_hum_mobile` → Cleanse | `calamitys_chant_mobile` → Heat Surge |
| `immersive_melodies:piano` | `measured_tempo_mobile` → Fortify | `iron_hammer_mobile` → Shockwave |
| `immersive_melodies:vielle` | `hearthsong_mobile` → Healing Circle | `winters_chill_mobile` → Frostwave |
| `immersive_melodies:didgeridoo` | `earthpulse_mobile` → Fortify | `stone_ward_mobile` → Earthquake |
| `immersive_melodies:bagpipe` | `steadfast_drone_mobile` → Fortify | `battle_march_mobile` → Heat Surge |
| `immersive_melodies:trumpet` | `brass_call_mobile` → Fortify | `war_cry_mobile` → Shockwave |
| `immersive_melodies:tiny_drum` | `march_tap_mobile` → Fortify | `war_drum_mobile` → Earthquake |
| `immersive_melodies:triangle` | `clear_ping_mobile` → Cleanse | `echoing_chill_mobile` → Frostwave |
| `immersive_melodies:handpan` | `stillwater_mobile` → Cleanse | `abyssal_rattle_mobile` → Poison Splash |
| `immersive_melodies:ender_bass` | `shade_resonance_mobile` → Fortify | `soul_tremor_mobile` → Heat Surge |

## Customizing and troubleshooting spells

- **Checking resolution:** Run `/effectiveinstruments spells` for provider status and catalog counts, or `/effectiveinstruments spells list [page]` to see why any preset resolves to a spell, legacy effects, or `unavailable`.
- **Keeping legacy effects on a customized preset:** If you edit `effects`, `durationTicks`, `tiers`, `polarity`, or `radius` in a shipped preset JSON, Effective Instruments detects the changed gameplay fingerprint and keeps your effects automatically (or set `"provider": "legacy"` explicitly).
- **Opting an edited preset back into spells:** Add `"provider": "irons_spells"` to the preset JSON, or write a schema-3 preset with an `action` block (see [Pack authors](PACK_AUTHORS.md#aura-preset-schema-v3)).
- **Configuration options:** All `[ironsSpellbooks]` settings are documented in [Configuration](CONFIGURATION.md#ironsspellbooks).
