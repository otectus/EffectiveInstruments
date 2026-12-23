# Contributing to Effective Instruments

Thanks for considering a contribution. This mod is small and opinionated,
so a few notes up front save everyone time.

## Dev setup

1. Clone the repo.
2. `./gradlew build` — this pulls Genshin Instruments and Even More
   Instruments from [Curse Maven](https://www.cursemaven.com/) at compile
   time only (both are `compileOnly` since 1.5.0). No local jars required.
3. `./gradlew runClient` launches a dev client without Genshin Instruments
   on the runtime classpath — useful for verifying the GI-absent code paths.
4. `./gradlew runClient -PdevRuntimeGenshin=true` launches a dev client
   with Genshin Instruments included at runtime so the stationary tier
   actually works in-game.
5. Iron's Spells 'n Spellbooks (1.7.0+) is also `compileOnly`.
   `-PdevRuntimeIrons=true` adds it and its required runtime (Iron's Lib,
   Curios, GeckoLib, Player Animator) to any run. `-PdevRuntimeEmi=true`
   and `-PdevRuntimeImJar=<path>` do the same for Even More Instruments and
   a local Immersive Melodies jar.

You need JDK 17 (Temurin recommended). The Gradle wrapper jar is
committed, so `./gradlew` works out of the box.

If you bump a dependency version, update the matching
`_file_id` property in `gradle.properties`. Look up file ids at
`https://www.curseforge.com/minecraft/mc-mods/<slug>/files`.

### Backend-quarantine invariant

Since 1.5.0, Genshin Instruments is an optional backend. Always-loaded
classes must not import `com.cstav.genshinstrument.*`. The audit grep
`grep -R "com.cstav.genshinstrument" src/main/java/` should return only
matches in `compat/genshin/` (the quarantined event handler and the
client-side reflection bridge). If you need to consume a new GI API,
either extend `GenshinInstrumentEventHandler` or add a method to the
reflection bridge — never import GI from a class that loads
unconditionally.

The same rule covers every optional mod. Only `compat/<modid>/` may import
or name (even in a string literal) that mod's classes; `compat/irons_spellbooks/`
is the only home of `io.redspace.ironsspellbooks`. `./gradlew check` enforces
this through `checkCompatAuditInvariant`, which also checks the mixin configs:

- each must be non-required;
- each must live in `compat/<modid>/mixin` with its plugin;
- each must list only mixins that exist.

Hooks into another mod must go through a version-gated, non-required
mixin config whose plugin verifies the pinned signatures before any
transformation. They must be inert outside EI's own cast scope.

## Scope

- The core feature set (aura presets, instrument mapping, selector UI,
  effect application) is intentionally minimal. Proposals to rework
  core mechanics need a design discussion before a PR.
- New config knobs are welcome when they address a modpack-author pain
  point. Aim for sensible defaults that preserve existing behavior.
- Avoid drive-by refactors. A bug fix should fix the bug, not also
  rename three variables.

## Tests

- Unit tests live under `src/test/java/`. They run on plain JUnit 5
  without a Minecraft runtime — keep it that way.
- Pure functions (e.g. `OverwritePolicy.shouldOverwrite`) can be tested
  directly. For logic that touches `ForgeRegistries` or `MobEffect`,
  mirror the approach in `InstrumentAuraMappingJsonTest` and parse a
  local-record version of the data.
- `./gradlew test` before pushing.
- Behavior that depends on another mod's real classes (native Iron's spell
  effects, hooks, field cleanup) belongs in the GameTests under
  `src/gametest/`, a separate source set that is never shipped. Run them with
  `./gradlew runGameTestServer -PdevRuntimeIrons=true -PdevRuntimeGenshin=true`.
  `./gradlew check` compiles them, so they cannot rot. GameTest coordinates
  are relative to the structure block, so the arena floor is at y=1.

## Commits

- Keep commit messages descriptive — the "why" matters more than the "what".
- No co-author tags unless you actually had a co-author.
- Don't amend published commits.

## Reporting bugs

Open an issue with: Minecraft version, Forge version, mod version,
list of other installed mods, and a log excerpt. Server-side bugs
should include `logs/latest.log` from a dedicated server if possible.

## Security

Please report security issues privately — see [`SECURITY.md`](SECURITY.md).
