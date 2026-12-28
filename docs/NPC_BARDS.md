# NPC bards

Effective Instruments generalizes the musician pipeline from players to any `LivingEntity`. Supported companion NPCs, summons, and tag-enabled mobs can hold an instrument, play audible musical phrases, and project auras or native Iron's spells around themselves.

## How NPC performances work

- **Eligibility:** An NPC must hold a non-broken, playable instrument (`InstrumentEligibility`) — accessories such as violin bows, bachi, records, or loopers do not qualify. Both stationary (GI/EMI/tagged) and mobile (Immersive Melodies) instruments work on NPCs.
- **Duration & cooldown:** When idle and off cooldown, an NPC performs for `npcs.performanceTicks` (default `200` ticks / `10s`), then rests for `npcs.performerCooldownTicks` (`60` ticks / `3s`, or `100` ticks minimum for Doggy Talents dogs). Eligibility is rechecked every `npcs.performerScanIntervalTicks` (`20` ticks).
- **Audible phrases:** Because backend instrument mods only expose player audio APIs, NPCs play short pentatonic phrases (`npcs.cuePhraseNotes = 6`, `npcs.cueNoteIntervalTicks = 6`, `npcs.cueVolume = 0.6`) using matching vanilla note-block sounds in the **Jukebox/Note Blocks (`RECORDS`)** sound channel while swinging the instrument's hand. Each phrase note on the stationary path consumes `1` durability (`2` for offensive auras).
- **Smaller radius & target caps:** Non-player performers scale aura radius by `npcs.performerAuraRadiusMultiplier` (default `0.75×`, so `16` blocks → `12` blocks) and cap targets at `npcs.maxTargetsPerTickPerPerformer` (`16`).
- **Owner & combat rules:** By default (`npcs.requireOwnerOnline = true`), owned NPCs only perform when their owner is online (ownerless NPCs like Ars Nouveau Starbuncles and unmarried MCA villagers bypass that check). Any combat target, recent damage, or adapter-specific work/combat state stops the performance immediately.
- **Capacity limits:** At most `4` NPCs per chunk (`npcs.maxPerformersPerChunk`), `8` per owner (`npcs.maxPerformersPerOwner`), and `256` server-wide (`npcs.maxPerformersPerServer`) can perform at once. Refused contenders wait in a fair FIFO queue for the next open slot.

## Supported NPC mods

| Mod (`id`) | Version | Where instrument goes | Owner model & target behavior | Combat / state vetoes & notes |
|---|---|---|---|---|
| **Recruits** (`recruits`) | `1.15.0+` | Recruit backpack inventory | `getOwnerUUID()`; same-owner recruits classify as `OWN_PET` (`respectRecruitsFaction` honors shared ownership; diplomacy relations are not read) | Target acquired, damaged, fleeing, or `shouldRest`. Config toggle `allowOffensiveAuras` (`true`) |
| **Guard Villagers** (`guardvillagers`) | `1.6.15+` | Main hand (fallback: off-hand) | `getOwnerId()`, else nearest player with Hero of the Village within `heroPlayerRadius` (`24` blocks) | Target acquired, damaged, aggressive, or patrolling. Goal priority `5` |
| **Easy NPC** (`easy_npc`) | `5.0+` | Main hand (fallback: off-hand) | Vanilla `OwnableEntity` | Target acquired, damaged, or aggressive. Caveat: profession swaps rebuild goals (re-injected on entity rejoin or reload) |
| **Doggy Talents Next** (`doggytalents`) | `1.18.64+` | **Off-hand** preferred (fallback: main hand) | Vanilla `TamableAnimal` | Target acquired, damaged, aggressive, or `BERSERKER`/`AGGRESSIVE` mode. Requires sitting or `DOCILE` mode (`requireSittingOrDocile = true`). Goal priority `6`; min `100`-tick cooldown |
| **Iron's Spells Summons** (`irons_spellbooks`) | `3.4+` / `3.16.x` | Main hand (fallback: off-hand) | `IMagicSummon.getSummoner()` + `SetSummonOwnerEvent` cache | Target acquired, damaged, or aggressive. Legacy `3.4.x` stops `60` ticks before `summon_timer` ends; `3.16.x` binds to summon liveness. Unresolved owners never cast offensive auras. Casts native spells via `PerformanceSpellCastEvent` |
| **Ars Nouveau** (`ars_nouveau`) | `4.0+` | Main hand (fallback: off-hand) | **Ownerless** (bypasses `requireOwnerOnline`; uses global target buckets) | Starbuncles perform when idle (`allowStarbuncle = true`; `allowFamiliars` is reserved/no-op) |
| **Touhou Little Maid** (`touhou_little_maid`) | `1.5.0+` | Main hand (fallback: off-hand) | Vanilla `TamableAnimal` | Target acquired, damaged, aggressive, or maid task UID containing `attack`, `combat`, or `guard`. Buff-only by default (`allowOffensiveAuras = false`). Supports both stationary GI/EMI goals and Brain-driven Immersive Melodies performances |
| **MCA Reborn** (`mca`) | `7.0+` / `8.0+` | Main hand (fallback: off-hand) | Married partner UUID via `EntityRelationship` (`net.conczin.mca` & legacy `net.mca`; `respectRelationships = true` treats spouse as `OWN_PET`) | Target acquired, damaged, aggressive, sleeping, trading, panicking, active MCA job/chore, or restrained/detained state (**MCA: Crime** custody/restraint and shared busy/detained markers via `NpcInteractionGuard`). Infected/zombie and hostile MCA villagers are excluded; temporary display props (`mca:temporary`, `townstead:prop`, `mca_suite:temporary_prop`) are ignored |
| **Pehkui** (`pehkui`, library) | `3.0+` | *(Radius hook only)* | *(Non-player performers only)* | Multiplies non-player aura radius by Pehkui `BASE` scale clamped to `0.1–8.0` (`respectScaleForRadius = true`). Player radius is never scaled |

> [!NOTE]
> Only one adapter claims any entity (in ServiceLoader order). Use `/effectiveinstruments npcs diagnose <entity>` to inspect which adapter owns a mob and why it is or is not playing.

## Companion controls

Owners (and operators; ownerless NPCs require operator permission) can control how their companion bards perform (`npcs.companionControls = true`):

- **In-world:** **Sneak + Use (right-click)** with an **empty main hand** on an NPC holding a playable instrument to cycle:
  `Automatic` (plays whenever idle) → `Quiet` (never starts automatically) → `Play a phrase` (plays one musical phrase immediately when eligible, then returns to `Automatic`). *(On NeoForge `1.21.1` and `26.1.2`, `EntityInteractSpecific` with 1-tick click deduplication ensures empty-hand `Sneak + Use` works cleanly on MCA Reborn `7.8+` villagers without double-toggling; companion controls stand down while either the player or NPC is detained/restrained.)*
- **In chat:**
  - `/effectiveinstruments bard <entity> info` — view current mode, last inhibition reason, and stored aura choices.
  - `/effectiveinstruments bard <entity> mode automatic|quiet` — toggle autonomous performing.
  - `/effectiveinstruments bard <entity> play` — request one phrase immediately.
  - `/effectiveinstruments bard <entity> aura default|off|<aura>` — choose which aura the NPC plays on its held instrument.

Companion modes persist per NPC UUID in `<world>/data/effectiveinstruments_companions.dat`, and NPC aura selections persist in `<world>/data/effectiveinstruments_mobile_selections.dat`.

## Tag-driven performers and enemy bards

Modpack authors can turn any `Mob` into a performer — or block specific mobs from playing — using entity-type tags (honored under both `effective_instruments:` and `effectiveinstruments:` namespaces):

- `#effective_instruments:force_performer`: Any tagged mob holding a playable instrument in either hand becomes an autonomous performer (uses `OwnerResolver` if owned, or plays ownerless).
- `#effective_instruments:player_proxy_owner`: Treats the tagged mob as a stand-in for its owning player (requires a resolved owner; counts toward `maxPerformersPerOwner`; classified as `OWN_PET` for its owner and `OTHER_PLAYER` for other players).
- `#effective_instruments:enemy_bard`: When `npcs.enemyBards = true` (off by default), tagged hostile mobs act as **enemy bards**. Their support auras buff other hostile (`Enemy`) mobs, while their offensive auras target players, villagers, and iron golems (ignoring tamed/owned animals and passive bystanders). Enemy bards play from the back line while their target is farther than `8` blocks away, stopping if the target closes in or hurts them.
- `#effective_instruments:never_performer`: Prevents the entity type from performing through any adapter or tag.

See [Pack authors](PACK_AUTHORS.md#entity-type-tags-item-tag-and-classification) for full tag lists, classification precedence, and `entity_classification.json` examples.

## Melodic Aura Invocation policy for NPCs (`1.8.0+`)

NPC bards cannot read the player pattern UI, so `melodicInvocation.npcPatternPolicy` defaults to **`LEGACY_AUTOMATIC`** — companion and autonomous NPCs keep performing their configured aura normally even when player instruments require note patterns. Pack authors who want stricter NPC rules on pattern-configured instruments can set:

- `REQUIRE_VERIFIED_EMITTER`: withholds NPC aura/spell activation on pattern-required instruments unless a verified note-emitter drives `EffectiveInstrumentsAPI.notifyNpcNotePlayed(...)` through the full pattern.
- `QUIET_WHEN_REQUIRED`: keeps NPCs silent (no aura/spell) on pattern-required instruments.
