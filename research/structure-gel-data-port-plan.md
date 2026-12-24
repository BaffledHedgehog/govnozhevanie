# Structure Gel data-only port plan

This supplements [native-adapter-review.md](native-adapter-review.md). It records a narrow normalization design after reading the public 1.21.4 Structure Gel implementation and parsing the existing prepared NBT. I downloaded no mod binaries. The only new local inputs were already-prepared v4 JSON/template payloads; source code was read through public GitLab raw pages.

## Exact implementation facts

`GelSinglePoolElement` extends vanilla `SinglePoolElement`, but changes placement: it removes the normal structure-block ignore processor, inserts `RemoveGelStructureProcessor` at index 0, calls `GelTemplate.placeInWorld`, then runs data handlers on the placed template and handles data markers. The codec also has a misspelled optional `ingore_entities` field. [GelSinglePoolElement.java](https://gitlab.com/modding-legacy/structure-gel-api/-/raw/1.21.4/src/main/java/com/legacy/structure_gel/core/structure/jigsaw/GelSinglePoolElement.java)

`RemoveGelStructureProcessor` maps any block in `structure_gel:gel` to that block’s replacement state; if the placed block is air, it returns null, so template air is skipped. `StructureGelBlock.getReplacementState()` defaults to air. [RemoveGelStructureProcessor.java](https://gitlab.com/modding-legacy/structure-gel-api/-/raw/1.21.4/src/main/java/com/legacy/structure_gel/api/structure/processor/RemoveGelStructureProcessor.java), [StructureGelBlock.java](https://gitlab.com/modding-legacy/structure-gel-api/-/raw/1.21.4/src/main/java/com/legacy/structure_gel/api/block/gel/StructureGelBlock.java)

`DataHandler.process` chooses one handler from its list, clears the handler block to air (or water when waterlogged), applies its configured chance, computes an offset transformed by facing/mirror, optionally snaps by gravity, then runs the handler and optional post-processing. The source code explicitly describes handlers as actions such as placing a chest or spawning an entity. [DataHandler.java](https://gitlab.com/modding-legacy/structure-gel-api/-/raw/1.21.4/src/main/java/com/legacy/structure_gel/api/data_handler/handlers/DataHandler.java)

The `ExtendedJigsawStructure` codec extends vanilla `JigsawStructure` and keeps the normal start pool, start jigsaw name, size, start height, expansion hack, heightmap, max distance, aliases, dimension padding, and liquid settings. Its differences are a larger size limit (`0..32`) and an optional `capability`; its piece-builder callback calls that capability. [ExtendedJigsawStructure.java](https://gitlab.com/modding-legacy/structure-gel-api/-/raw/1.21.4/src/main/java/com/legacy/structure_gel/api/structure/ExtendedJigsawStructure.java). Vanilla 26.3’s jigsaw codec documents `size` as `0..20`. [26.3 JigsawStructure source reference](https://mc-packet-reference.netlify.app/26.x/source/net/minecraft/world/level/levelgen/structure/structures/jigsawstructure/)

## Prepared NBT examples

These values are from the existing prepared source pack JSON, after base64/gzip decode, and are not reconstructed examples:

- `dungeons_plus:end_ruins/pylon/medium` contains a `structure_gel:data_handler` block entity with offset `(0,0,0)` and one handler: type `structure_gel:dynamic_spawner`, entry `dynamic_spawner_type=dungeons_plus:end_ruins_phantom`.
- `dungeons_plus:end_ruins/tower/mid_2` has a chest handler with `loot=dungeons_plus:end_ruins/common` and `generation_chance=0.5`. Other tower templates have the same loot with chance omitted (default `1`) or `0.75`.
- `dungeons_plus:reanimated_ruins/center/frozen_0` has a chest handler with `loot=dungeons_plus:reanimated_ruins/frozen` and `lootr_compat=true`; another has `chest=minecraft:trapped_chest`, `loot=dungeons_plus:reanimated_ruins/frozen_map`, `lootr_compat=true`.
- Reanimated Ruins templates have `block_state` handlers for `minecraft:tnt`, `minecraft:tnt[unstable=true]`, and `minecraft:tnt[unstable=false]`.
- Reanimated Ruins templates also have entity handlers for `minecraft:tnt_minecart` and `minecraft:minecart`; the End Ruins templates have entity handlers for persistent endermen and phantoms.

The data handler’s `handlers` list has one entry for each of the examples above, so there is no weighted handler-choice ambiguity in these examples. However, the available fields still include chances, offsets, gravity, orientation, and post-processing at the marker level; all must be checked, not assumed away.

## Safe normalization rules

Treat this as a pre-registration normalization pass over decoded, pinned template NBT and source JSON. Preserve pool element weights, template IDs, jigsaw blocks, positions, state properties, and processor order. Do not execute mod code, dynamic-spawner definitions, loot functions, or entity callbacks.

1. **Gel fillers.** For a gel palette state with no explicit replacement override, replace it with `minecraft:air`. This matches the upstream `getReplacementState()` default. Keep ordinary source air distinct. The source processor also suppresses placed air. To preserve the processor’s order relative to authored processors, either implement an equivalent native Nexus processor at the same first position or accept only gel elements whose authored processor list is empty. Do not put an `ignore air` processor before source processors unless the source order is proven equivalent. Gel blocks with non-air `replacement_state` require exact state mapping and should be rejected if that target cannot be encoded.
2. **Chest handler.** Only adapt a single `structure_gel:chest` handler when `generation_chance` is absent/1.0; there is exactly one handler; `offset` is zero; gravity is false; `mark_post_processing` is false; and there are no unsupported handlers on the same marker. Replace the data-handler block with the requested chest state, carrying compatible facing/axis/waterlogged properties. Add a vanilla chest block-entity entry with `id`, `LootTable`, and `LootTableSeed`; leave the original loot-table resource ID intact for Nexus’s normal runtime loot mapping. Preserve `chest` variants like trapped chest. Reject non-unit chance, random handler choice, nonzero offsets/gravity, and post-processing.
3. **Lootr compatibility.** `lootr_compat=true` requests optional Lootr-specific behavior. Vanilla chest NBT cannot preserve that per-player behavior. Keep the loot table ID, but mark the conversion as behavior-limited and reject it when exact Lootr semantics are required; do not silently claim equivalence.
4. **Block-state handler.** Convert only a single, unit-chance, zero-offset, no-gravity handler whose target is a native block state with no block-entity tag. The TNT examples meet the target-state part; encode the exact state string and retain `unstable` property. A supplied handler `tag` for a block entity needs a separate state/tag codec path; otherwise reject it.
5. **Entity handler.** Convert only if the entity is a native type, chance is exactly 1, offset/gravity are supported exactly, and there is no custom tag, equipment, death-loot table, or random mob finalization requirement. A vanilla template entity record must carry the entity ID and source data at the transformed position. The current End Ruins phantom/enderman entries use mobs and upstream calls mob finalization; do not treat them as equivalent to a raw template entity. TNT/minecart entries may be representable, but first verify their exact data and rotation semantics. Reject anything outside the proven case.
6. **Spawner handlers.** A `structure_gel:dynamic_spawner` whose key names a custom `DynamicSpawnerType` is unsupported without understanding that spawner’s tick logic. Do not reinterpret it as a vanilla mob spawner. A `structure_gel:vanilla_spawner` may be converted only when its entity type, spawn delays, counts, ranges, and NBT can all be expressed in a vanilla spawner block entity. Anything custom remains a controlled unsupported marker.
7. **Unknown handlers.** Reject the containing resource (and any structure root that depends on it) with a reason naming the handler type and template path. Never remove an unknown marker or drop its entity/block-entity NBT silently.

### Normalized examples (shape only; not yet emitted assets)

A unit-chance chest marker with offset zero can become a native palette/block entry plus vanilla block-entity NBT:

```json
{
  "state": "minecraft:trapped_chest[facing=north]",
  "nbt": {
    "id": "minecraft:chest",
    "LootTable": "dungeons_plus:reanimated_ruins/frozen_map",
    "LootTableSeed": 0
  }
}
```

This shape is conditional on preserving the source chest state/facing and passing the source table ID through the established Nexus loot remap. The observed `lootr_compat=true` means this example is not fully Lootr-equivalent.

A unit-chance TNT marker with zero offset and no block-entity NBT becomes the exact native state:

```json
{"state":"minecraft:tnt[unstable=false]"}
```

For gel, pre-normalize a palette state such as `structure_gel:blue_gel` to `minecraft:air` and retain the upstream semantics of a first-stage processor that skips source-air placements. A plain type rename is insufficient if that ordering cannot be represented.

## Root-level adapter gate

Every `structure_gel:extended_jigsaw` root includes a `capability` in the Dungeons Enhanced / Dungeons Plus roots inspected here. Although its other fields mostly correspond to vanilla jigsaw fields and their sample sizes are below vanilla’s current 20 maximum, the capability is executable behavior, not passive metadata.

For example, Dungeons Plus `end_ruins` capability rejects starts when a 3×3 set of surface samples is below Y=56, removes pieces below Y=20 or hanging over the void, and extends end-stone supports beneath selected tower bases. Reanimated Ruins capability removes pieces too high above the surface; its custom piece also applies type-specific block-state transformations and data-marker behavior. These are authored geometry/generation semantics, not safe to erase. [EndRuinsStructure.java](https://gitlab.com/modding-legacy/dungeons-plus/-/raw/1.20.4/src/main/java/com/legacy/dungeons_plus/structures/end_ruins/EndRuinsStructure.java), [ReanimatedRuinsStructure.java](https://gitlab.com/modding-legacy/dungeons-plus/-/raw/1.20.4/src/main/java/com/legacy/dungeons_plus/structures/reanimated_ruins/ReanimatedRuinsStructure.java)

Therefore, none of the failed Structure Gel roots examined here currently qualify as a complete data-only faithful root conversion:

- Dungeons Enhanced `castle`: capability plus gel entity data and thousands of gel filler palette entries.
- Dungeons Enhanced `deep_crypt`: capability, gel fillers, and a named processor list (`dungeons_enhanced:air_to_cobweb`) whose ordering against gel-to-air must remain exact.
- Dungeons Plus `end_ruins`: capability plus dynamic spawner, entity, and probabilistic chest handlers.
- Dungeons Plus reanimated ruins (frozen/mesa): capability plus block-state, entity, and Lootr chest handlers; handler behavior itself is only partly reducible to vanilla NBT.

Useful low-level normalization candidates, if a later root without custom capability is found, are unit-chance `block_state` markers and unit-chance chest markers without `lootr_compat`. The currently inspected source roots do not form an eligible whole-root set. This distinction prevents a generic marker converter from inflating the count with structures whose generation callbacks remain missing.

## Byte accounting

No mod archives were downloaded during this research. The prepared v4 source archives were already local before this task; template NBT decoding was in-memory. Public source files were read from Structure Gel GitLab and Dungeons Plus GitLab. Five Structure Gel handler implementation files fetched for inspection total 17,859 response bytes (`ChestHandler` 3,010; `EntityHandler` 6,007; `BlockStateHandler` 2,286; `DynamicSpawnerHandler` 2,548; `VanillaSpawnerHandler` 4,008). Other source pages were viewed in-browser and not saved as local artifacts.
