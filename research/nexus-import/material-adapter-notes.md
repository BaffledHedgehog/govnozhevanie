# Nexus import material adapter notes

`NexusImportMaterials.propose` is an offline audit suggestion helper. It does not
change runtime block placement and it does not create a global fallback. The
importer should write each accepted mapping into that project's explicit
`block_remap` map, then keep the existing strict unknown-block rejection.

The helper only returns `minecraft:` IDs found in the current `BuiltInRegistries.BLOCK`.
It preserves source state requirements only when the target block has each exact
property and accepts its exact value. Unknown values (including provider-shaped
values that are not plain state values) produce no suggestion; the importer must
resolve randomized/property providers separately.

Mappings are intentionally limited to recognizable geometry or semantics:

- Unknown logs/wood/trunks, leaves, planks, fences, gates, doors, stairs, and
  slabs use oak forms unless the source name identifies a vanilla wood kind.
- Unknown ore geometry uses iron ore and preserves deepslate context.
- Recognizable stone, masonry, glass, clay, sand, gravel, ice, wool, and simple
  flora use matching vanilla shapes/materials where the target state can hold
  every required property.
- Clearly named chests, barrels, spawners, signs, furnaces, and vanilla work
  stations can map to their native counterpart. The proposal flags blocks with
  block entities; import code must preserve/check their entity data separately.
- Unknown machines, pipes, generators, controllers, planters, pots, and other
  ambiguous interactive blocks return no suggestion. No machine is guessed to
  be stone.

The helper cannot decide whether a source block is safe from its NBT payload,
loot table, entity data, or behavior. It only sees an ID and required state
properties. An accepted geometric analog can still materially change gameplay;
keep mappings explicit and review their provenance before compiling a Nexus.
MIT/CC/ARR source licenses remain tracked by the source catalog and do not imply
permission to redistribute altered templates.
