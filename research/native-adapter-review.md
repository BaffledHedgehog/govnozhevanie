# Native adapter research: Structure Gel and Big Globe

## Scope and evidence

This review covers two recurring failures in the v5 native audit: `structure_gel:gel_single_pool_element` (paired with `structure_gel:extended_jigsaw`) and `bigglobe:delegating`. I inspected prepared v4 source records and v5 audit checkpoints. The prepared records retain resource paths, JSON, compressed template bytes, and source SHA-256. No source payload was modified and no native build was run.

Checkpoint `00042-751f6ac68d23.json` rejects `dungeons_enhanced:castle` and `dungeons_enhanced:deep_crypt` because the native pool-element registry has no `structure_gel:gel_single_pool_element`. Checkpoint `00082-9bb2e7010339.json` reports the same for three Dungeons Plus roots.

## Structure Gel

### Observed data shape

Dungeons Enhanced 6.4.1 (Modrinth version `fdZQM6tY`) castle root at `data/dungeons_enhanced/worldgen/structure/castle.json` uses `structure_gel:extended_jigsaw`. Its root has `biomes`, `capability`, `max_distance_from_center`, `project_start_to_heightmap`, `size`, `start_height`, `start_pool`, `step`, `terrain_adaptation`, and `use_expansion_hack`. Pools use `gel_single_pool_element` with `location`, `override_liquid_settings`, `processors`, and `projection`. Prepared JSON SHA-256: `0401a24c0319212981e4f548508b14c2336e59e280a1331ac81e4c2b1a66956f`.

The deep crypt root at `data/dungeons_enhanced/worldgen/structure/deep_crypt.json` also uses `extended_jigsaw`. Its gel elements select template locations and processors, including `dungeons_enhanced:air_to_cobweb`. SHA-256: `9d9fc90edae87fc02d2acb7c21f2c0a7b8f040fb0dfafc0685df2505605583fc`.

Dungeons Plus 1.6.0 (version `pK9dpWOi`) includes `dungeons_plus:end_ruins` and frozen/mesa reanimated ruins. They have meaningful pool weights, `rigid` or `terrain_matching` projection, and named processor lists. Prepared hashes:

- `data/dungeons_plus/worldgen/structure/end_ruins.json`: `36723863770788d54c468ea4f48cbdc4c410bf3cac858893e3a62c312943f372`
- `data/dungeons_plus/worldgen/structure/reanimated_ruins_frozen.json`: `0b65f7d1a9b0d28ed8df5a68fd12e3c5ae8401ab51706b876a916ab7da7bb32e`
- `data/dungeons_plus/worldgen/structure/reanimated_ruins_mesa.json`: `7c312bd0b7ea35bb93538ba7ee8bd5dc805aa6c1124cdb0721e573c14a44cd07`

A read-only palette scan of prepared template NBT found custom entries including `structure_gel:blue_gel`, `cyan_gel`, `yellow_gel`, `data_handler`, `entity`, `dynamic_spawner`, `chest`, and `block_state`. These are present in actual template palettes.

### Semantics and adapter boundary

The Structure Gel project describes a jigsaw-structure API. Its changelog says gel blocks can act automatically during structure generation; Data Handlers can apply a “Becomes” block state before their normal operation and mark positions for post-processing; and dynamic spawners/data handlers are registered systems. These operations are callbacks on template contents, separate from pool geometry. [Structure Gel API project and changelog](https://modrinth.com/mod/structure-gel-api/changelog)

Changing only `gel_single_pool_element` to `minecraft:single_pool_element` can preserve template location, pool weight, projection, processor reference, and resulting NBT geometry, but it does not implement Gel marker conversions, Data Handler behavior, entity/spawner callbacks, post-processing, or any special `override_liquid_settings` behavior. The root `extended_jigsaw` also remains custom, with `use_expansion_hack` and source-specific metadata to account for. The API’s public docs describe it as a jigsaw structure API; Dungeons Plus itself is presented as a Structure Gel showcase. [Structure Gel API overview](https://modrinth.com/project/structure-gel-api), [Dungeons Plus](https://modrinth.com/project/dungeons-plus)

**Conclusion:** do not accept a generic single-pool alias as faithful. A type-only pool adapter preserves piece selection but leaves marker behavior unresolved. A faithful implementation needs a targeted Structure Gel-compatible template placement pass and root adapter that preserve stored NBT geometry, implement or reject each marker/callback kind, and retain actual pool selection. Do not replace these with generic rooms or proxy geometry.

### Loot and entity cautions

The source palettes include `structure_gel:chest`, `data_handler`, `entity`, and `dynamic_spawner`. Palette presence does not establish how each template’s block-entity NBT is interpreted by Structure Gel. Do not claim that loot tables, entity initialization, spawner configuration, or data-handler actions survive when the callback is omitted. A safe adapter should inspect and test each marker’s original NBT and either execute its documented equivalent or fail the structure explicitly.

## Big Globe `delegating`

### Observed data shape

Rejected roots are small wrappers. Examples from prepared source packs:

```json
{"biomes":"#bigglobe:has_structure/vanilla/nether_fortress","delegate":"betterfortresses:fortress","type":"bigglobe:delegating"}
{"biomes":"#bigglobe_dnt:collections/badlands","delegate":"nova_structures:badlands_miner_outpost","type":"bigglobe:delegating"}
{"biomes":"#bigglobe:has_structure/vanilla/woodland_mansion","delegate":"nova_structures:illager_manor","type":"bigglobe:delegating"}
```

The first is `data/bigglobe_betterfortresses/worldgen/structure/fortress.json` from project `modrinth-1sigzyxb-418887d9`. Big Globe DNT examples are in `data/bigglobe_dnt/worldgen/structure/*.json` from `modrinth-37h8oqf2-5d0d692f`; that prepared pack contains 96 roots, many targeting `nova_structures:*`. Wrapper JSON itself contains no local geometry.

Some delegates resolve within the same prepared project. For example, Big Globe Better Fortresses pack `modrinth-e4fkak60-a3c18136` includes a `bigglobe:betterfortresses/fortress` wrapper delegating to `betterfortresses:fortress`, and that target root is present in the same project’s prepared structures. Other roots, including Big Globe DNT and Better Jungle Temples examples, lack the delegate root in their project assets. The v5 checkpoint rejects them with `Imported root requires a native structure adapter: bigglobe:delegating`.

### Semantics and adapter boundary

Big Globe’s public project page says structures from other mods need a data pack to generate in Big Globe worlds. Its release notes also describe structures being delegated in Big Globe worlds, confirming that this is a Big Globe integration type, not a vanilla spelling. [Big Globe project](https://modrinth.com/project/big-globe), [Big Globe release notes](https://github.com/Builderb0y/BigGlobe/releases)

The observed fields show at least two dependencies: `delegate` selects another structure root, while `biomes` refers to Big Globe-specific biome sets or structure tags. A generic adapter cannot turn this wrapper into a stand-alone structure by substituting a pool or template.

There is a narrow potentially faithful case: if the delegated root and its entire pool/template/processor closure are present and validated, an adapter could reuse that exact closure while replacing only the wrapper biome condition with a source-preserving native equivalent. This is safe only when the Big Globe biome tag can be expanded exactly in the target registry and the delegate’s placement fields are compatible. If the delegate is absent, its closure is missing, or the tag cannot be resolved without broadening eligibility, the wrapper must remain an explicit missing-dependency/unsupported result.

**Conclusion:** no universal `bigglobe:delegating` adapter is justified. Implement only a narrow typed resolver for complete local delegate closures and fully resolved biome tags. Reject unresolved cross-project delegates. Do not infer placement or create proxy geometry. This is especially important for Big Globe DNT, where many wrappers target `nova_structures:*` and are not backed by local roots in this source asset.

## Source references

- Dungeons Enhanced and its structure count/description: [Modrinth](https://modrinth.com/project/dungeons-enhanced).
- Dungeons Plus, described as a Structure Gel showcase: [Modrinth](https://modrinth.com/project/dungeons-plus).
- Structure Gel changelog: [Modrinth changelog](https://modrinth.com/mod/structure-gel-api/changelog).
- Big Globe project page: [Modrinth](https://modrinth.com/project/big-globe).
- Big Globe source repository and releases: [GitHub repository](https://github.com/Builderb0y/BigGlobe), [release notes](https://github.com/Builderb0y/BigGlobe/releases).
