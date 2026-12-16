# Legacy random-dimension generator audit

## Scope and evidence

This compares the authorized 26.2 datapack generator with the current Java Nexus
implementation. The earlier bounded audit read the generator README and relevant
ranges of `gen_enchantments.py`, `gen_item_modifiers.py`, `gen_advancements.py`
and their dimension-writer call sites. It did not inspect full generated worlds
or ingest the whole datapack. The legacy root was:

`C:/Users/yarik_temp/AppData/Roaming/FreesmLauncher/instances/26.2/minecraft/saves/datapuk/datapacks/random_dim/`

The table is updated for fresh native enchantments, typed abilities, expanded
entity factories and generated special-mob passenger graphs. A comparable
feature does not imply a source-level port or full behavior parity.

| Area | Current status | Concrete coverage and remaining difference |
|---|---|---|
| Dimension geometry and density | Partial, independently implemented | `NexusProfile`, `NexusCompiler`, terrain density and atlas helpers produce persistent varied geometry, volumetric fields and layers. This is not a reproduction of every legacy recursive density-tree choice or distribution. |
| Biome surfaces, features and carvers | Partial | Native biome/placed-feature prototypes, procedural surfaces, bounded carver pools and per-biome choices are present. Cave column frequencies and material palettes vary. The legacy authored feature library and every exclusive per-biome allocation rule are not all recreated. |
| Structures and jigsaw rooms | Partial | Native structure prototypes and procedural room/jigsaw definitions are generated. The complete legacy authored template and pool collection is not imported. |
| Loot and item components | Expanded native implementation | Actual loot rolls generate count-one artifacts, compatible enchantment levels, typed abilities and capability-checked native component changes. Container objects can retain unopened native chest tables. This is not the old generic predicate-linked loot modifier authoring framework. |
| Enchantments | Fresh native generator implemented | `NexusEnchantmentGenerator` composes all 31 native effect component families, six value effects, seven level-based value forms and three provider types. Equipment profiles, native conditions, names and effect compositions are fresh. Vanilla entries supply compatible discovery tags. Existing saved enchantments retain their original definitions. |
| Custom item/mob actions | New typed Java implementation, not a full command port | `NexusAbility` has 149 event names, 74 action kinds, 16 positions, 11 target modes, 15 filters, conditions and rare-tailed parameters. Contextual event variants share native hooks; they are not 149 independent hooks. Older `NexusPrograms` and right-click/attack `NexusItemActions` remain functional. Arbitrary legacy commands/functions, selectors and every legacy function combination are not interpreted. |
| Predicates and item modifiers | Partial replacement of useful behavior | Typed activation conditions, native enchantment requirements and item component mutation now cover practical portions of these features. There is still no general legacy predicate/item-modifier registry generator or arbitrary composed command-function framework. |
| Advancement goals and teleport rewards | Partial | Persistent routes/portals and the global `recipe_catalog/nexus_first_entry` milestone exist. The legacy per-dimension hidden multi-condition goal tree and its generated function rewards are not reproduced. |
| Time and environment | Partial | Native world clocks, copied timeline definitions, environment/dimension variation and typed clock/weather actions are present. This does not claim generation of every legacy environment attribute/timeline combination. |
| Spawners | Normal block/cart opt-in implemented; trial/vault framework absent | Generated randomized World Decay block spawners and spawner minecarts use the shared all-entity factory, saved settings, broad light rules and loaded population caps. Ordinary unedited spawners remain native. No equivalent generic normal/ominous trial-spawner and vault configuration generator is emitted. |
| Ecology | Expanded implementation with different rules | A stable per-world subset can include native mobs, supported objects/projectiles and registered variants, with explicit technical exclusions. Native Mob classification includes villagers/golems. User-selected distance, cap, lifetime and loaded-only rules are implemented. The old strict per-biome spawn-cost/whitelist/tag-merging system is not reproduced wholesale. |
| Special mobs and riders | Generated implementation | One or two distinct seed-selected special species retain the limited resource-loot policy. Special roots and generated riders receive persistent typed programs, compatible gear and attribute/property variation. Nested native rider graphs share an eight-entity/six-generated-level bound and population/collision checks. This does not generate arbitrary AI or every possible NBT field. |

## What the typed pipeline changes

The early implementation copied and retitled vanilla enchantments and had only a
small bounded action vocabulary. Fresh enchantment definitions now compose
native effect trees. New per-item/per-mob typed programs add independently drawn
actions, positions, targets, conditions and native registry choices. Item
components are changed only where the original item supports the capability.
They do not require a separate global registry entry for every generated item.

The compositional space is much larger than a list of hard-coded powers, but no
claim is made that every combination has been individually exercised, that
149 event names mean 149 engine hooks, or that all old Python emitters have been
ported. The source schema and execution bounds are documented in
[Generated abilities](nexus-generated-abilities.md) and
[Trigger catalogue](nexus-ability-triggers.md).

## Persistence and quality

Quality is a nonnegative fractional utility estimate, not a 0-100 percentage or
an absolute power ranking. Every actual artifact loot roll samples a nominal
budget using the depth-dependent distribution; integer steps, available effects
and native action bounds can change the final displayed value. Names, colors,
sounds and particles do not increase that value. See
[Artifact quality](nexus-artifact-quality.md).

Old found items keep their original native enchantment IDs/effects and unrelated
fields. Legacy worlds receive an appended `v2/` enchantment catalogue once;
unopened loot redirects to it, and the resulting definitions are persisted.
Previously opened inventories and terrain are not rewritten. Existing legacy
item-action programs are retained alongside the new data component pipeline.

Ordinary native drops are retained. The selected special species alone use the
world's limited resource pool; expanded ecology does not turn every native
species into a special resource mob. Persistent mob programs are saved in native
entity attachments and restored with the entity, including riders.

## Remaining limits and verification

Unimplemented legacy areas remain the general predicate/modifier command
framework, per-dimension generated goal trees, trial/vault config generation,
the complete authored structure/feature library, arbitrary AI and all native NBT
fields. Their absence is a feature gap, not an instruction to run old datapack
commands inside the mod.

Natural ecology retains loaded population caps and transient expiry. Artifact
actions bypass those spawn caps and pace large target searches, counts and effect
lists through resumable work; jobs are not persisted across shutdown. Passenger
graphs retain structural limits. Numeric quality and generated parameter tails
have no configured tier ceiling, while native number representations and
individual mechanics retain their own limits. Runtime/client success must be
reported from the actual current validation run; documentation of a probe or a
passing compilation is not itself a claim that gameplay verification passed.
