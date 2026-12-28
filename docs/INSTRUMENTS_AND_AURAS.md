# Instruments and auras

Effective Instruments ships **42 instrument mappings** and **84 unique aura presets** — one support (positive) aura and one offensive (negative) aura per instrument. Every shipped aura has a unique effect combination.

When [Iron's Spells 'n Spellbooks](IRONS_SPELLS.md) is installed, those same 84 auras cast native Iron's spells instead of potion effects unless customized or switched to `LEGACY` mode.

## Stationary vs. mobile tiers

Effective Instruments splits instruments into two tiers based on how their backend mod works:

| Feature | Stationary tier | Mobile tier |
|---|---|---|
| **Backends** | Genshin Instruments, Even More Instruments, or third-party screens via API / `screenClassAllowlist` | Immersive Melodies (`0.6.0+`) |
| **How you play** | Open a handheld instrument screen or interact with a placed block instrument (Keyboard, Koto) within `8` blocks | Hold a playing IM instrument (autoplay `playing=true`) or play notes in free-play |
| **Activation** | First qualifying note (tap or held-note attack; note release never counts), subject to `noteThresholdMin` | Checked every `mobileTier.pulseIntervalTicks` (default `20` ticks / `1s`) |
| **Default radius** | `16` blocks (`general.defaultRadius`) | `8` blocks (`mobileTier.defaultRadius`, preset cap `32`) |
| **Refresh & linger** | Refreshes every `10` ticks while notes stay within `noteWindowTicks` (`100` ticks / `5s`); closes on exit | Refreshes every pulse; lingers for `mobileTier.lingerTicks` (`60` ticks / `3s`) after stopping |
| **Tier precedence** | Always runs when active | Suppressed while the same player has an active stationary aura (`suppressWhenStationaryActive = true`) |

> [!NOTE]
> **Accessories are ignored.** Non-instrument items from instrument mods — such as Even More Instruments' violin bow, bachi, records, and looper — are not mapped or tagged as instruments, so they never trigger auras or gain durability tracking.
>
> **Placed instruments** (such as a placed Even More Instruments Keyboard or Koto) must stay within `8` blocks on play (`10` blocks before auto-closing the session) and take no durability wear because the backend does not provide per-block item identity.

## The Aura Selector and status line

When you open a supported instrument screen, the **Aura Selector** appears in the top-right corner:

![Musical notes drifting around a player performing with a wooden harp at sunset in a jungle](/screenshots/docs/effective-instruments/harp-performance-in-world.webp "Stationary and mobile performances project directional sound cues and timed aura pulses.")

- **`D` (Use instrument default):** Plays the server's mapped default aura for this instrument. If the instrument has no mapping on the server (for example, a custom tagged instrument), `D` is omitted and you pick directly from available auras.
- **`∅` (Off / practice):** Disables aura and spell output so you can play normally. By default, practicing still wears the instrument (`general.practiceModeWearsInstrument = true`).
- **`▲` (Green-bordered tiles):** Support (positive) auras.
- **`▼` (Red-bordered tiles):** Offensive (negative) auras.

Choices persist **per world, per instrument, and per tier** (saved in `<world>/data/effectiveinstruments_mobile_selections.dat`), so your `Default`, `Off`, or explicit pick is restored whenever you reopen that instrument — and can also be changed via `/effectiveinstruments aura`.

Under the selector (and above the hotbar while playing a mobile instrument with the HUD visible), a compact status line reports your current performance state:

- **Waiting for notes / Melodic pattern progress (`1.8.0+`):** Displays progress toward `noteThresholdMin` in default `LEGACY_ACTIVITY` mode, or accessible per-note sequence progress (`◆` matched / `◇` remaining, numeric step counter `k/N`, and next-note token `· <token>` when `hintVisibility = FULL`, or hidden prompt when `HIDDEN`) when an instrument is configured for `SELECTED_PATTERN` or `PATTERN_SELECTS_AURA`. Order matters rather than rhythm; run `/effectiveinstruments aura guide` while holding an instrument to view allowed pattern hints.
- **Manual verified notes required (`1.8.0+`):** Displays `Manual verified notes required for pattern invocation` when a pattern-required instrument receives activity-only input (such as Immersive Melodies autoplay) under `REQUIRE_MANUAL_VERIFIED`; audio continues normally while magical invocation waits for manual notes.
- **Active (`▲` / `▼`):** Shows the running aura and live count of affected targets.
- **Practising (aura off):** `Off` mode is selected.
- **Mobile aura paused — stationary aura active:** Stationary performance is overriding mobile output.
- **Instrument broken:** Durability reached `0`; repair on an anvil to continue.
- **Auras are turned off on this server:** Master toggle `general.enabled` is `false`.

## Targeting, overlap, and duets

### Who is affected

Target eligibility is evaluated server-side before effects or spells apply:

- **Support (positive) auras** always include **yourself** and **your own tamed pets/allies** (including married MCA spouses, Recruits, Guard Villagers under Hero of the Village, and Iron's summons). Other players (`true`), other players' pets (`true`), villagers (`true`), iron golems (`true`), passive mobs (`false`), and hostile mobs (`false`) follow `[positiveTargeting]` toggles.
- **Offensive (negative) auras** always spare **yourself** and **your own pets/allies**, as well as scoreboard allies when friendly fire is off, other players and their pets when server PvP is off, and summons whose owner cannot be resolved. Under the default `offensiveTargeting.includeAllNonPets = true` (`preset = FROM_FLAGS`), every other living entity in range except other players' pets is targeted (with `otherPlayers` still gated by `offensiveTargeting.includeOtherPlayers`). Switch `offensiveTargeting.preset` to `HOSTILES_ONLY` or set `includeAllNonPets = false` for per-category control.
- **Target caps & priority:** Up to `maxTargetsPerTick` entities (`32` stationary, `16` mobile) are admitted per performer per tick in strict priority order: musician → own pets → other players → other players' pets → villagers → iron golems → passive mobs → hostile mobs (ties broken by distance, then UUID).
- **Entity tags & overrides:** Entities in `#effective_instruments:ignore` are excluded from **both** positive and offensive auras.

### Fair effect overlap and cleanup

Effective Instruments tracks every potion effect it applies in an `EffectLedger`:

- **Strongest-wins (`effectOverwritePolicy = REFRESH_TIES`):** By default, an aura refreshes equal-tier effects and never downgrades stronger effects from beacons or potions.
- **Shared songs:** If two bards play the same aura and one stops, the surviving bard's effects remain active rather than stripping the target.
- **Clean release:** Switching auras, closing the instrument, or going silent removes only the effects placed by that performer (never external potions or beacons). Positive effects apply as `ambient` particles; offensive debuffs use non-ambient particles so hits are clearly visible.

### Melodic Aura Invocation (`1.8.0+`, opt-in)

By default (`LEGACY_ACTIVITY`), playing any qualifying note activates your selected aura just like `1.7.x`. Server owners and modpack authors can opt individual instruments — or the whole server via `[melodicInvocation]` — into **order-based note patterns**:

- **`SELECTED_PATTERN`:** Choose an allowed aura in the selector (or `/effectiveinstruments aura`), then play its `2–12` note pattern in order to authorize it. Mistyped notes retain the longest valid prefix smoothly.
- **`PATTERN_SELECTS_AURA`:** Play any allowed aura's pattern on that instrument to select and authorize it mid-session (switching patterns cleanly releases the prior aura's tracked effects without bypassing spell cooldowns). Mistyped notes restart at most at the newly played note so a mistake can never trigger an unintended aura.
- **Order, never rhythm:** Pause freely between notes up to `melodicInvocation.patternInactivityResetTicks` (default `200` ticks / `10s`). Simultaneous distinct notes on the same tick reset partial progress rather than guessing order; held-note releases never advance or break patterns.
- **Session vs. per-invocation latching:** Under `SESSION` (default), completing a pattern sustains channeling as long as you keep playing until silence, close, hand/slot swap, dimension change, or reload. Under `PER_INVOCATION`, you repeat the pattern for each legacy aura pulse or committed Iron's spell.
- **Practice & hints:** Select `∅` (**Off**) any time to practice freely without invoking auras or spells. Hover selector tiles or run `/effectiveinstruments aura guide` to inspect sequences according to `hintVisibility` (`FULL`, `PROGRESS_ONLY`, or `HIDDEN`).

### Cosmetic duets

When **two or more active performers** (players or NPCs) play **support (positive)** auras within `8` blocks of each other (`duets.range`) while not in combat, they form a **duet** (or ensemble):

- A trail of blended-color `aura_note` particles links the performers together.
- A short local amethyst chime plays (`duets.sound`, subject to `visuals.duetSound` on each client), gated per group by `duets.cueCooldownTicks` (default `200` ticks / `10s`).
- Duets are purely cosmetic — potion levels, target caps, and durability wear do not change.

---

## Stationary instruments and auras (31 pairs)

### Genshin Instruments (7 instruments)

| Instrument (`id`) | Positive aura (`id`) | Effects (Duration) | Offensive aura (`id`) | Effects (Duration) |
|---|---|---|---|---|
| Windsong Lyre (`genshinstrument:windsong_lyre`) | **Zephyr's Blessing** (`zephyrs_blessing`) | Speed I (`8s`) | **Zephyr's Wrath** (`zephyrs_wrath`) | Slowness II, Weakness I (`4s`) |
| Vintage Lyre (`genshinstrument:vintage_lyre`) | **Echoes of Antiquity** (`echoes_of_antiquity`) | Regeneration I (`8s`) | **Echoes of Decay** (`echoes_of_decay`) | Wither I, Mining Fatigue I (`5s`) |
| Floral Zither (`genshinstrument:floral_zither`) | **Bloom Veil** (`bloom_veil`) | Absorption I, Saturation I (`8s`) | **Withering Bloom** (`withering_bloom`) | Poison II, Weakness I (`5s`) |
| Glorious Drum (`genshinstrument:glorious_drum`) | **Warcry Cadence** (`warcry_cadence`) | Strength I, Resistance I (`8s`) | **Battle Fanfare** (`battle_fanfare`) | Weakness II, Slowness I (`4s`) |
| Nightwind Horn (`genshinstrument:nightwind_horn`) | **Moonlit Passage** (`moonlit_passage`) | Night Vision I, Slow Falling I (`13s`) | **Ebon Dirge** (`ebon_dirge`) | Blindness I, Nausea I (`6s`) |
| Ukulele (`genshinstrument:ukulele`) | **Sunkissed Serenade** (`sunkissed_serenade`) | Luck I (`10s`) | **Mischief Melody** (`mischief_melody`) | Blindness I, Poison I (`4s`) |
| Djem Djem Drum (`genshinstrument:djem_djem_drum`) | **Rhythm of the Earth** (`rhythm_of_the_earth`) | Haste I, Jump Boost I (`8s`) | **Earth Tremor** (`earth_tremor`) | Slowness I, Mining Fatigue II (`4s`) |

### Even More Instruments — Core (8 instruments)

| Instrument (`id`) | Positive aura (`id`) | Effects (Duration) | Offensive aura (`id`) | Effects (Duration) |
|---|---|---|---|---|
| Guitar (`evenmoreinstruments:guitar`) | **Wanderer's Anthem** (`wanderers_anthem`) | Speed I, Jump Boost I (`8s`) | **Storm Drifter** (`storm_drifter`) | Weakness I, Slowness I (`4s`) |
| Keyboard (`evenmoreinstruments:keyboard`) | **Harmonic Resonance** (`harmonic_resonance`) | Regeneration I, Haste I (`8s`) | **Discordant Chord** (`discordant_chord`) | Slowness I, Hunger I (`5s`) |
| Koto (`evenmoreinstruments:koto`) | **Tranquil Current** (`tranquil_current`) | Water Breathing I, Dolphin's Grace I (`13s`) | **Fathomless Pull** (`fathomless_pull`) | Nausea II, Slowness I (`6s`) |
| Pipa (`evenmoreinstruments:pipa`) | **Silk Road Vigor** (`silk_road_vigor`) | Speed I, Strength I (`8s`) | **Winds of War** (`winds_of_war`) | Wither I (`5s`) |
| Saxophone (`evenmoreinstruments:saxophone`) | **Smoky Allure** (`smoky_allure`) | Hero of the Village I (`10s`) | **Bleeding Note** (`bleeding_note`) | Weakness I, Levitation I (`3s`) |
| Shamisen (`evenmoreinstruments:shamisen`) | **Ghost Flame** (`ghost_flame`) | Fire Resistance I, Strength I (`10s`) | **Spectral Wail** (`spectral_wail`) | Nausea III (`4s`) |
| Trombone (`evenmoreinstruments:trombone`) | **Bulwark Fanfare** (`bulwark_fanfare`) | Resistance I, Absorption II (`8s`) | **Obsidian Blast** (`obsidian_blast`) | Levitation I, Slowness II (`5s`) |
| Violin (`evenmoreinstruments:violin`) | **Heartstring Aria** (`heartstring_aria`) | Regeneration I, Absorption I (`10s`) | **Dirge of Grief** (`dirge_of_grief`) | Wither I, Nausea I (`6s`) |

> [!TIP]
> **Economy note for server owners:** **Smoky Allure** (Saxophone) and **Chiming Revival** (Bell Note Block Instrument) grant **Hero of the Village I**, which discounts villager trades. You can disable either preset via `"enabled": false` in a datapack or config override (see [Pack authors](PACK_AUTHORS.md)).

### Even More Instruments — Note Block Instruments (16 instruments)

| Instrument (`id`) | Positive aura (`id`) | Effects (Duration) | Offensive aura (`id`) | Effects (Duration) |
|---|---|---|---|---|
| Harp (`evenmoreinstruments:harp_note_block_instrument`) | **Skyward Zephyr** (`skyward_zephyr`) | Luck I, Speed I (`8s`) | **Skyward Blight** (`skyward_blight`) | Nausea I, Slowness I (`4s`) |
| Bass (`evenmoreinstruments:bass_note_block_instrument`) | **Rumbling Anthem** (`rumbling_anthem`) | Saturation I, Strength I (`8s`) | **Rumbling Curse** (`rumbling_curse`) | Hunger I, Weakness I (`5s`) |
| Bass Drum (`evenmoreinstruments:basedrum_note_block_instrument`) | **Thunderous Cadence** (`thunderous_cadence`) | Haste I, Strength I (`8s`) | **Thunderous Dirge** (`thunderous_dirge`) | Mining Fatigue II, Weakness I (`5s`) |
| Snare Drum (`evenmoreinstruments:snare_note_block_instrument`) | **Drumline Vigor** (`drumline_vigor`) | Speed II, Jump Boost II (`8s`) | **Drumline Blight** (`drumline_blight`) | Levitation II, Slowness II (`4s`) |
| Hi-Hat (`evenmoreinstruments:hat_note_block_instrument`) | **Artisan Tempo** (`artisan_tempo`) | Haste I, Luck I (`8s`) | **Artisan's Curse** (`artisan_curse`) | Mining Fatigue I, Nausea I (`4s`) |
| Bell (`evenmoreinstruments:bell_note_block_instrument`) | **Chiming Revival** (`chiming_revival`) | Regeneration I, Hero of the Village I (`10s`) | **Tolling Entropy** (`tolling_entropy`) | Weakness II, Wither II (`6s`) |
| Chime (`evenmoreinstruments:chime_note_block_instrument`) | **Starlit Grace** (`starlit_grace`) | Night Vision I, Dolphin's Grace I (`13s`) | **Starlit Malice** (`starlit_malice`) | Blindness II, Nausea I (`5s`) |
| Flute (`evenmoreinstruments:flute_note_block_instrument`) | **Fleetfoot Lilt** (`fleetfoot_lilt`) | Speed I, Slow Falling I (`8s`) | **Fleetfoot Fall** (`fleetfoot_fall`) | Levitation I, Slowness I (`4s`) |
| Guitar (`evenmoreinstruments:guitar_note_block_instrument`) | **Troubadour's March** (`troubadour_march`) | Strength I, Night Vision I (`10s`) | **Troubadour's Dirge** (`troubadour_dirge`) | Blindness I, Weakness I (`5s`) |
| Xylophone (`evenmoreinstruments:xylophone_note_block_instrument`) | **Craftwork Rondo** (`craftwork_rondo`) | Haste I, Saturation I (`8s`) | **Craftwork Rot** (`craftwork_rot`) | Hunger I, Mining Fatigue I (`5s`) |
| Iron Xylophone (`evenmoreinstruments:iron_xylophone_note_block_instrument`) | **Ironwright Anthem** (`ironwright_anthem`) | Resistance I, Haste I (`8s`) | **Ironwright's Curse** (`ironwright_curse`) | Mining Fatigue I, Weakness I (`5s`) |
| Cow Bell (`evenmoreinstruments:cow_bell_note_block_instrument`) | **Pasture Serenade** (`pasture_serenade`) | Luck I, Regeneration I (`10s`) | **Pasture Rot** (`pasture_rot`) | Nausea II, Wither I (`6s`) |
| Didgeridoo (`evenmoreinstruments:didgeridoo_note_block_instrument`) | **Hearthlight Drone** (`hearthlight_drone`) | Night Vision I, Fire Resistance I (`13s`) | **Hearthshade Dirge** (`hearthshade_dirge`) | Blindness I, Wither I (`6s`) |
| Bit (`evenmoreinstruments:bit_note_block_instrument`) | **Pixel Pulse** (`pixel_pulse`) | Haste II, Jump Boost II (`8s`) | **Pixel Rot** (`pixel_rot`) | Mining Fatigue II, Slowness II (`4s`) |
| Banjo (`evenmoreinstruments:banjo_note_block_instrument`) | **Wayfinder's Reel** (`wayfinders_reel`) | Luck II, Speed II (`8s`) | **Wayfinder's Lament** (`wayfinders_lament`) | Nausea II, Slowness II (`5s`) |
| Pling (`evenmoreinstruments:pling_note_block_instrument`) | **Bellwether Toll** (`bellwether_toll`) | Haste I, Night Vision I (`10s`) | **Bellwether Rot** (`bellwether_rot`) | Blindness I, Mining Fatigue I (`5s`) |

---

## Mobile instruments and auras (11 pairs)

Mobile auras from Immersive Melodies use lighter Level-I effects (except Abyssal Rattle's Nausea II), shorter durations, and a smaller `8`-block default radius so you can move freely while playing.

| Instrument (`id`) | Positive aura (`id`) | Effects (Duration) | Offensive aura (`id`) | Effects (Duration) |
|---|---|---|---|---|
| Flute (`immersive_melodies:flute`) | **Windstep** (`windstep_mobile`) | Speed I, Dolphin's Grace I (`3s`) | **Gale Shock** (`gale_shock_mobile`) | Slowness I (`3s`) |
| Lute (`immersive_melodies:lute`) | **Traveler's Hum** (`traveler_hum_mobile`) | Luck I, Jump Boost I (`3s`) | **Calamity's Chant** (`calamitys_chant_mobile`) | Poison I (`3s`) |
| Piano (`immersive_melodies:piano`) | **Measured Tempo** (`measured_tempo_mobile`) | Haste I (`3s`) | **Iron Hammer** (`iron_hammer_mobile`) | Weakness I (`3s`) |
| Vielle (`immersive_melodies:vielle`) | **Hearthsong** (`hearthsong_mobile`) | Regeneration I, Fire Resistance I (`3s`) | **Winter's Chill** (`winters_chill_mobile`) | Slowness I, Mining Fatigue I (`3s`) |
| Didgeridoo (`immersive_melodies:didgeridoo`) | **Earthpulse** (`earthpulse_mobile`) | Jump Boost I (`3s`) | **Stone Ward** (`stone_ward_mobile`) | Mining Fatigue I (`3s`) |
| Bagpipe (`immersive_melodies:bagpipe`) | **Steadfast Drone** (`steadfast_drone_mobile`) | Resistance I (`3s`) | **Battle March** (`battle_march_mobile`) | Weakness I, Nausea I (`3s`) |
| Trumpet (`immersive_melodies:trumpet`) | **Brass Call** (`brass_call_mobile`) | Strength I (`2s`) | **War Cry** (`war_cry_mobile`) | Weakness I, Glowing I (`2s`) |
| Tiny Drum (`immersive_melodies:tiny_drum`) | **March Tap** (`march_tap_mobile`) | Speed I, Haste I (`3s`) | **War Drum** (`war_drum_mobile`) | Slowness I, Glowing I (`3s`) |
| Triangle (`immersive_melodies:triangle`) | **Clear Ping** (`clear_ping_mobile`) | Night Vision I (`5s`) | **Echoing Chill** (`echoing_chill_mobile`) | Blindness I (`5s`) |
| Handpan (`immersive_melodies:handpan`) | **Stillwater** (`stillwater_mobile`) | Water Breathing I (`5s`) | **Abyssal Rattle** (`abyssal_rattle_mobile`) | Nausea II (`5s`) |
| Ender Bass (`immersive_melodies:ender_bass`) | **Shade Resonance** (`shade_resonance_mobile`) | Fire Resistance I (`4s`) | **Soul Tremor** (`soul_tremor_mobile`) | Wither I, Darkness I (`4s`) |
