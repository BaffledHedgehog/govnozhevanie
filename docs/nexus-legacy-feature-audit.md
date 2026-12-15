# Legacy random-dimension generator audit

## Scope

Read-only comparison of the authorized 26.2 datapack's generator README and
the relevant generator modules against the current Nexus compiler, domains,
and enchantment program code. No generated world or full datapack output was
inspected. The legacy README describes generator intent; module references
below identify the corresponding emitters. This is a feature gap inventory,
not a claim that the current Nexus generator is a full port.

Legacy source: `C:/Users/yarik_temp/AppData/Roaming/FreesmLauncher/instances/26.2/minecraft/saves/datapuk/datapacks/random_dim/`.

| Area | Status | Evidence and concrete difference |
|---|---|---|
| Dimension geometry and density | Partial | Legacy README lines 12, 16–20 describes open/cavern/void geometry, broad minY/height variation, recursive random density trees, and biome-cluster terrain. Current `NexusCompiler.generate()` builds bounded noise/gradient shapes, while saved native terrain and atlas codecs are selected at `NexusCompiler.java:46–68, 175–220`; profiles retain a small geometry/terrain family set (`NexusProfile.java:22–45`). This gives distinct worlds but not the old arbitrary density-tree generator. |
| Per-biome surfaces, features, and carvers | Partial | Legacy README lines 18–22 promises individual biome surface profiles and disjoint feature/carver pools. Current `NexusCompiler.java:124–174, 221–240` clones native biome and placed-feature prototypes and varies supported fields; `NexusDomains.java:18–28, 79–80` creates a small random carver pool and selects from it per biome. No equivalent old 50-feature authoring pool or full per-biome exclusive allocation is present in these sources. |
| Structures and jigsaw rooms | Partial | Legacy README lines 23, 30 includes a broad structure pool and multi-piece jigsaw rooms. Current `NexusCompiler.structures()` clones native structure prototypes (`NexusCompiler.java:256–280`), and `NexusTemplates.generate()` creates procedural rooms and jigsaw data (`NexusTemplates.java:18–54`). The custom rooms are present; the legacy pack's broad authored template/pool library is not represented by these current generators. |
| Loot contents and item components | Partial | Legacy README line 24 describes per-container/entity tables, many loot functions, conditions, and extensive component mutation. Current Nexus loot retains ordinary vanilla mob drops, gives only the one or two seed-selected special species a bounded resource pool, and adds count-one artifact books with stored enchantments, marker, localized lore and utility-based quality. Native action loot and saved reward migration are also covered by `nexus-rewards` checks. The old broad predicate-linked modifier system and component-randomization framework are not reproduced. |
| Enchantment definitions | Partial | Legacy README line 28 describes randomly authored enchantments across all native effect component types and providers. `gen_enchantments.py:4241–4371` builds those enchantments; `NexusDomains.enchants()` instead clones a vanilla enchantment, adjusts a few fields, and adds a custom program to `post_attack` for some variants (`NexusDomains.java:30–51`). Cloned vanilla effects remain available, but this is a narrower generation model. |
| Custom enchantment and item actions | Partial | Legacy `gen_enchantments.py:1153, 4032–4108, 4371` emits `run_function` effects and matching command functions, with predicate/item-modifier helpers; `generate_dimension.py:6122–6125` writes those functions. Current `NexusPrograms` dispatches saved IDs to Java through bounded operations. Enchantment effects remain a subset of the legacy function/context/predicate system. Separate saved item-action programs now support right-click and attack, native block-interaction priority, and saved cooldown groups; these use the Java action dispatcher rather than generated functions. The bounded legacy sources do not show a separate generic item-use action system. |
| Predicates and item modifiers | Absent from current Nexus generation | Legacy README line 29 and `gen_item_modifiers.py:195–630, 762` generate predicates and composed loot item modifiers. The current Nexus generation path has no corresponding registry definitions in `NexusCompiler` or `NexusDomains`; basic native loot functions in `NexusDomains.loot()` do not replace that framework. |
| Advancement-driven goals and teleport rewards | Partial | Legacy README line 31 describes three generated advancements per dimension, hidden multi-condition goals, and function rewards that teleport and grant effects/rewards; `gen_advancements.py:4978` is the generator entry point and `generate_dimension.py:6095–6125` writes advancement/reward functions. Current Nexus routes and portal travel are implemented in `NexusWorlds`, but do not generate that per-world goal/reward tree. This patch adds one global first-entry discovery under the Nexus Key catalog branch; it is not a recreation of those per-dimension goals. |
| Dimension time/environment | Partial | Legacy README lines 13–14, 32 describes broad randomization of dimension attributes and custom timelines. Current `NexusCompiler.generate()` clones overworld timelines and modifies a selected dimension-type prototype (`NexusCompiler.java:102–116, 243–254`). It retains native time tracks but does not reproduce the legacy all-attribute generator. |
| Trial spawners and vault configs | Absent from current Nexus generation | Legacy README line 27 describes generated normal/ominous trial-spawner and vault configurations. There are no trial-spawner or vault registry emitters in the bounded current Nexus sources (`NexusCompiler`, `NexusDomains`, `NexusTemplates`). |
| Spawn ecology | Partial | Legacy README line 35 specifies strict spawn-placement whitelists, caps/costs, per-biome species assignment, and spawnable-block tag merging. Current `NexusDomains.ecology()` defines native spawn data, while `NexusEcology` also admits registered custom Mob variants through bounded spawning in already-loaded areas. Every Nexus world selects one or two special vanilla species from a limited pool; ordinary mob drops remain vanilla and only those species use the special resource pool. This is not the legacy per-biome cost and tag-merge system. |

## Changes after this audit

`NexusRewardDefinitions` now saves three to five native item-action programs per
world. `NexusItemActions` binds them to right-click or attack, keeps native block
interaction priority, and uses saved cooldown groups. These are a new Java
implementation of the requested item actions, using the existing bounded
`NexusPrograms` operations rather than a command/function interpreter.

Generated enchanted rewards and action items receive Artifact lore, utility-based
quality and count-one loot functions. Ordinary mob drops are retained; only one
or two seed-selected special species use the world's limited resource pool.
`NexusEcology` admits registered custom Mob variants with bounded loaded-only
spawning. Atlas v3 replaces extruded cave sheets with volumetric fields and
removes height-domain water sheets while retaining bounded local fluid basins.
Custom sky materials have verified vanilla and Sodium paths; Voxy's built-in
LOD shader loader reads classpath assets, so a normal resource pack cannot
override those shaders. The broader legacy gaps listed above remain explicit;
this patch does not claim complete parity with that generator.

## First-entry advancement hook

The new catalog advancement is `recipe_catalog/nexus_first_entry`, parented to
`recipe_catalog/nexus_key`. It uses an impossible criterion because the
dynamic Nexus dimension IDs cannot be expressed as a static JSON changed-
dimension condition. `NexusAdvancements.awardFirstEntry(player)` checks that
the player's level is already a Nexus and awards only while the advancement is
incomplete. Call it immediately after a successful teleport in
`NexusWorlds.teleportAt`; that is the actual-entry boundary. English and Russian
titles/descriptions are in the mod language files, without placeholders.
