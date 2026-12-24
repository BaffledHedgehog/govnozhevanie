# Formations Overworld surface template review

## Pinned source

- Project: Formations Overworld 1.0.5c
- Artifact: `https://cdn.modrinth.com/data/KX1XC0Oo/versions/jRPqlunS/formationsoverworld-1.0.5c-mc1.21%2B.jar`
- Revision: `jRPqlunS`
- Archive size: 600,780 bytes
- Archive SHA-256: `8ac52001fd43b70bdb72209198152ae44137b476cf9124618f3c7106b95524ba`
- Modrinth metadata marks the project `LicenseRef-All-Rights-Reserved`; the archive has no embedded license/notice file. Keep this output local-only and do not bundle it as a redistributable resource.
- Original files retained for this review: `.tools/nexus-source-research/batch-surface-adaptations/formations-overworld-1.0.5c.jar`.

## Reviewed templates

All four selected NBT files were read from the pinned archive as data. Each has a single palette, only `minecraft:` palette block IDs, no jigsaw blocks, and complete authored geometry. The standalone adapter creates a depth-zero rigid pool containing the same NBT geometry.

| Source NBT | Standalone template ID | Dimensions | Block entries | Block entities | NBT gzip SHA-256 |
| --- | --- | ---: | ---: | ---: | --- |
| `data/formationsoverworld/structure/tiny_house1.nbt` | `formationsoverworld:tiny_house1` | 11×7×10 | 769 | 4 | `b5ca8bb456be5da70e02f858f62b3e2232455db75a8b8a8286de3345d8bc9e72` |
| `data/formationsoverworld/structure/small_house/house1.nbt` | `formationsoverworld:small_house/house1` | 12×10×11 | 1,319 | 2 | `e9690b8b10c5ab9071af6de68fe2b5fc0d2aaf51192381a8fa8203e87f0fdbc2` |
| `data/formationsoverworld/structure/log_shelter.nbt` | `formationsoverworld:log_shelter` | 11×4×6 | 263 | 1 | `2b84f5801db42921566d2369946768c93bab9ed573361a49a98aba8337313e59` |
| `data/formationsoverworld/structure/mushroom_hut1.nbt` | `formationsoverworld:mushroom_hut1` | 5×5×5 | 125 | 0 | `29e6bf0fca6526b067fbf9b2cb01f92b2f8266204230be9e109fb0da33a232f7` |

The associated source roots are `tiny_house`, `small_house`, `log_shelter`, and `mushroom_hut`, whose `formations:simple` JSON selects the corresponding family IDs. These NBT files are actual members of those family namespaces and are complete non-jigsaw templates.

## Adaptation boundary

The adapter records each as `complete_building`, not as an exact implementation of `formations:simple`. It places the authored NBT through a native depth-zero rigid jigsaw structure. Source biome allowlists, frequency/spacing, terrain adaptation, and any Formations-specific placement improvements are not carried over. The standalone generated roots use the importer’s generic overworld biome filter and `surface_structures` step. Block entities remain in the imported NBT; no material remaps were needed for the four palettes.

The scratch importer output is `.tools/nexus-source-research/batch-surface-adaptations/catalog.json`, with the per-source asset beside it and the exact adapter at `.tools/nexus-source-research/batch-surface-adaptations/formations-overworld-adapter.json`. The importer also includes 30 original `formations:simple` / `formations:pieced` JSON roots in that payload. Those custom roots are not part of this adaptation and must not be reported as native-ready structures unless a later native audit demonstrates support; the four standalone roots are the only explicit adapted buildings here.
