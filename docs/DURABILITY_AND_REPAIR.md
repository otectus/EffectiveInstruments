# Durability and repair

Every tracked instrument has a persistent durability meter: **`EIDurability` stack NBT** on Forge `1.20.1`, or the synced **`effectiveinstruments:durability` (`DataComponentType<Integer>`)** data component on NeoForge `1.21.1` / `26.1.2` (which transparently migrates legacy `CUSTOM_DATA` `"EIDurability"` stacks on read). Existing instruments found or crafted before installing Effective Instruments start at full durability automatically.

## Which items track durability

An item tracks durability if it meets any of these rules:

1. It has a row in the durability table (`data/<ns>/effectiveinstruments/aura/durability/*.json` or `config/effective_instruments/instrument_durability.json`).
2. It appears in a stationary or mobile instrument mapping (`instrument_map` / `mobile_instrument_map`).
3. It is tagged `#effectiveinstruments:instruments` (or `#effective_instruments:instruments`).

Accessories from instrument mods (violin bows, bachi, records, loopers) and temporary display props (`mca:temporary`, `townstead:prop`, `mca_suite:temporary_prop`) are excluded, so they never wear out. Items added only via a mapping or tag without an explicit durability row inherit `durability.defaultMax` (default `1200`) with material repair disabled.

## How wear and breaking work

- **Stationary wear:** Consumes `durability.costPerNote` (default `1`) per tap or per held-note attack on the **played hand's** item stack. Note releases never consume durability. Placed block instruments (such as placed keyboards or kotos) take no durability damage.
- **Mobile wear:** Consumes `durability.costPerMobilePulse` (default `1`) once per pulse (`20` ticks) during active autoplay or verified free-play. Browsing the Immersive Melodies list silently costs `0` durability.
- **Offensive multiplier & melodic patterns (`1.8.0+`):** Playing a negative-polarity aura multiplies wear by `offensiveTargeting.durabilityCostMultiplier` (default `2×`). When an instrument uses `SELECTED_PATTERN` or `PATTERN_SELECTS_AURA`, pending/incomplete notes before a pattern completes wear at the base `1×` rate (no extra charges and no refunds on mistyped notes), and the completing note plus active session notes apply the resolved aura's polarity multiplier once.
- **Practice mode (`Off`):** Playing with `Off` selected still wears the instrument by default (`general.practiceModeWearsInstrument = true`); set it to `false` for wear-free practice.
- **Creative mode:** Creative players do not wear out instruments by default (`durability.creativeImmunity = true`).
- **NPC bards:** Each stationary phrase note played by an NPC wears its held instrument by `1×` (or `2×` for offensive) when `durability.enabled = true`. Mobile NPCs wear their instrument per pulse.
- **Warnings and visual bar:**
  - A vanilla-style green → yellow → red bar renders along the bottom of damaged instrument slots (hidden at full durability).
  - Tooltips display `Instrument Durability: <cur>/<max>`, the anvil repair material (`Repair with <item> (+<n> each)`), and with advanced tooltips (`F3+H`), the server's wear policy.
  - At `10%` or less remaining durability, an action-bar warning alerts you once per second.
  - At `0` durability, the instrument plays the vanilla item-break sound and particles, turns **broken**, cancels further note/aura output, and displays a broken warning when opened or played. Broken instruments are **not destroyed** — they stay in your inventory until repaired.

## Repairing on an anvil

Effective Instruments adds two anvil repair behaviors without needing any crafting-table recipes:

```
  Anvil Repair (Two Modes)
  ┌───────────────────────────┐     ┌───────────────────────────┐
  │ [Damaged Instrument]      │  +  │ [Damaged Instrument]      │  →  Repaired (+12% max bonus)
  └───────────────────────────┘     └───────────────────────────┘
  ┌───────────────────────────┐     ┌───────────────────────────┐
  │ [Damaged Instrument]      │  +  │ [Repair Material Stack]   │  →  Repaired (+repairPerUnit each)
  └───────────────────────────┘     └───────────────────────────┘
```

### 1. Combine two damaged copies

Put two copies of the **same instrument** in the anvil slots:

- **Restored durability:** `min(maxDurability, leftCurrent + rightCurrent + floor(maxDurability * anvilCombineBonusPercent / 100))` (default bonus: `12%` of max).
- **Keeps left-slot NBT:** Enchantments, custom names (unless changed or cleared in the anvil text field), and third-party song NBT from the **left** slot are preserved; enchantments on the right slot are not merged.
- **XP cost:** Uses the higher `RepairCost` of both inputs (`nextCost = max(leftCost, rightCost) * 2 + 1`), charging `nextCost + 2` levels.

### 2. Repair with material

Put a damaged instrument in the left slot and its repair material in the right slot:

- **Consumed items:** Only as many items as needed to reach `maxDurability` (`ceil((max - current) / repairPerUnit)`), up to the stack size in the right slot.
- **XP cost:** Updates the left stack's `RepairCost` (`prev * 2 + 1`) and charges `nextCost + (materialsUsed * 2)` levels.
- Like vanilla tools, prior-work cost doubles each anvil operation (`prev * 2 + 1`), eventually reaching `Too Expensive!` in survival.

> [!TIP]
> Server operators can inspect or fix durability directly with `/effectiveinstruments durability {get | set <n> | repair}`.

---

## Shipped durability and repair material table

All 42 canonical instruments ship with `maxDurability` (`800`, `1200`, or `1600`) and a repair material restoring `1/5` of max per item (`160`, `240`, or `320`).

### Genshin Instruments & Even More Instruments (Core)

| Instrument (`id`) | Max durability | Repair material | Restored per item |
|---|---|---|---|
| Windsong Lyre (`genshinstrument:windsong_lyre`) | `1200` | Phantom Membrane (`minecraft:phantom_membrane`) | `240` |
| Vintage Lyre (`genshinstrument:vintage_lyre`) | `1200` | Gold Ingot (`minecraft:gold_ingot`) | `240` |
| Floral Zither (`genshinstrument:floral_zither`) | `1200` | Leather (`minecraft:leather`) | `240` |
| Glorious Drum (`genshinstrument:glorious_drum`) | `1600` | Leather (`minecraft:leather`) | `320` |
| Nightwind Horn (`genshinstrument:nightwind_horn`) | `1200` | Ender Pearl (`minecraft:ender_pearl`) | `240` |
| Ukulele (`genshinstrument:ukulele`) | `800` | String (`minecraft:string`) | `160` |
| Djem Djem Drum (`genshinstrument:djem_djem_drum`) | `1600` | Leather (`minecraft:leather`) | `320` |
| Guitar (`evenmoreinstruments:guitar`) | `1200` | String (`minecraft:string`) | `240` |
| Keyboard (`evenmoreinstruments:keyboard`) | `1600` | Redstone Dust (`minecraft:redstone`) | `320` |
| Koto (`evenmoreinstruments:koto`) | `1200` | String (`minecraft:string`) | `240` |
| Pipa (`evenmoreinstruments:pipa`) | `1200` | String (`minecraft:string`) | `240` |
| Saxophone (`evenmoreinstruments:saxophone`) | `1200` | Copper Ingot (`minecraft:copper_ingot`) | `240` |
| Shamisen (`evenmoreinstruments:shamisen`) | `1200` | String (`minecraft:string`) | `240` |
| Trombone (`evenmoreinstruments:trombone`) | `1600` | Copper Ingot (`minecraft:copper_ingot`) | `320` |
| Violin (`evenmoreinstruments:violin`) | `1200` | String (`minecraft:string`) | `240` |

### Even More Instruments — Note Block Instruments

| Instrument (`id`) | Max durability | Repair material | Restored per item |
|---|---|---|---|
| Harp (`evenmoreinstruments:harp_note_block_instrument`) | `1200` | String (`minecraft:string`) | `240` |
| Bass (`evenmoreinstruments:bass_note_block_instrument`) | `1200` | String (`minecraft:string`) | `240` |
| Bass Drum (`evenmoreinstruments:basedrum_note_block_instrument`) | `1600` | Leather (`minecraft:leather`) | `320` |
| Snare Drum (`evenmoreinstruments:snare_note_block_instrument`) | `1600` | Leather (`minecraft:leather`) | `320` |
| Hi-Hat (`evenmoreinstruments:hat_note_block_instrument`) | `800` | Leather (`minecraft:leather`) | `160` |
| Bell (`evenmoreinstruments:bell_note_block_instrument`) | `1200` | Gold Ingot (`minecraft:gold_ingot`) | `240` |
| Chime (`evenmoreinstruments:chime_note_block_instrument`) | `800` | Iron Ingot (`minecraft:iron_ingot`) | `160` |
| Flute (`evenmoreinstruments:flute_note_block_instrument`) | `800` | Feather (`minecraft:feather`) | `160` |
| Guitar (`evenmoreinstruments:guitar_note_block_instrument`) | `1200` | String (`minecraft:string`) | `240` |
| Xylophone (`evenmoreinstruments:xylophone_note_block_instrument`) | `1200` | Copper Ingot (`minecraft:copper_ingot`) | `240` |
| Iron Xylophone (`evenmoreinstruments:iron_xylophone_note_block_instrument`) | `1200` | Iron Ingot (`minecraft:iron_ingot`) | `240` |
| Cow Bell (`evenmoreinstruments:cow_bell_note_block_instrument`) | `800` | Copper Ingot (`minecraft:copper_ingot`) | `160` |
| Didgeridoo (`evenmoreinstruments:didgeridoo_note_block_instrument`) | `1200` | Bamboo (`minecraft:bamboo`) | `240` |
| Bit (`evenmoreinstruments:bit_note_block_instrument`) | `1200` | Redstone Dust (`minecraft:redstone`) | `240` |
| Banjo (`evenmoreinstruments:banjo_note_block_instrument`) | `1200` | String (`minecraft:string`) | `240` |
| Pling (`evenmoreinstruments:pling_note_block_instrument`) | `1200` | Redstone Dust (`minecraft:redstone`) | `240` |

### Immersive Melodies

| Instrument (`id`) | Max durability | Repair material | Restored per item |
|---|---|---|---|
| Flute (`immersive_melodies:flute`) | `800` | Feather (`minecraft:feather`) | `160` |
| Lute (`immersive_melodies:lute`) | `1200` | String (`minecraft:string`) | `240` |
| Piano (`immersive_melodies:piano`) | `1600` | Redstone Dust (`minecraft:redstone`) | `320` |
| Vielle (`immersive_melodies:vielle`) | `1200` | String (`minecraft:string`) | `240` |
| Didgeridoo (`immersive_melodies:didgeridoo`) | `1200` | Bamboo (`minecraft:bamboo`) | `240` |
| Bagpipe (`immersive_melodies:bagpipe`) | `1600` | Leather (`minecraft:leather`) | `320` |
| Trumpet (`immersive_melodies:trumpet`) | `1600` | Copper Ingot (`minecraft:copper_ingot`) | `320` |
| Tiny Drum (`immersive_melodies:tiny_drum`) | `800` | Leather (`minecraft:leather`) | `160` |
| Triangle (`immersive_melodies:triangle`) | `800` | Iron Ingot (`minecraft:iron_ingot`) | `160` |
| Handpan (`immersive_melodies:handpan`) | `1600` | Iron Ingot (`minecraft:iron_ingot`) | `320` |
| Ender Bass (`immersive_melodies:ender_bass`) | `1600` | Ender Pearl (`minecraft:ender_pearl`) | `320` |
