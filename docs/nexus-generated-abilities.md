# Nexus generated abilities and entities

## Typed item and mob programs

`NexusAbility` persists a trigger, activation conditions, cooldown and an immutable
list of effects in a native codec. Each effect independently contains a position,
target and typed action with a registry ID and numeric parameters. Items use the
`govnoshevanie2:nexus_ability` data component. Generated special mobs and their
riders use persistent Fabric attachments. Existing `NexusItemActions` and
`NexusPrograms` remain supported for previously saved action items/enchantments.
No command interpreter, generated mcfunction, reflection or external datapack is
needed to execute a typed program.

The current schema contains **149 event names, 54 action kinds, ten position
modes, six target modes and five entity filters**. Event names include contextual
variants and timer scopes; they do not represent 149 independent native hooks.
For example, `hurt_fire` refines successful damage handling, and `tick_water`
checks the owner's state during paced passive dispatch. The exact event sources,
carrier rules and capability checks are in [Trigger catalogue](nexus-ability-triggers.md).
A player interaction hook does not imply that a mob can perform that interaction.

Generation draws one effect 80% of the time, two effects 15% of the time, and
three through ten effects in the remaining 5%. The position, target, action,
registry choice, strength, duration, count and activation conditions provide a
large compositional space. This is not a catalogue of 100,000 pre-authored or
individually tested abilities. Many different programs share the same native
primitive; their targets and parameters determine the resulting behavior.

| Part | Implemented choices |
|---|---|
| Position | Self feet/eye, aimed block, supplied hit point, direct target position, nearby living target, random ring, local forward/side/up offset, above, below. |
| Target | Self, direct entity with nearby fallback, nearest filtered entity, a bounded nearby group, block, point. |
| Entity filter | Living entity, Mob, hostile, player, any entity. Native Mob classification includes villagers and golems. |
| Conditions | Chance, owner health fraction range, minimum event amount, and an optional sneaking/wet/burning/airborne flag. |
| Parameters | Numeric strength, duration, bounded radius and count. Search/spawn work does not grow with numeric quality. |

Block actions require a block target. Entity actions do not accept a block or
point target. Moving a block uses its native falling-block representation rather
than an entity-motion call on a block. Direct-target generation is limited to
events that can carry an entity; missing direct targets use a nearby fallback.
Items receive only trigger names compatible with their native capabilities.

## Action families

The 54 serialized kinds are grouped below. Convenience kinds such as slow fall
and shield apply native effects; they are not extra custom status-effect types.

| Family | Kinds |
|---|---|
| Health and survival | Heal, normal/credited magic damage, ignite, extinguish, freeze, air, food, saturation, exhaustion, XP, repair, item damage. |
| Motion | Push, pull, launch, dash, teleport, swap, look, blink, vortex. |
| Creature state | Registry-selected native mob effect/removal, remove all effects, temporary native attribute modifier, slow fall, resistance shield, absorption, glow, blindness, weakness, speed. |
| Native entities | Supported projectile, allowed entity/custom variant, item, lightning, evoker fangs. Projectile abilities set the actor as owner and launch along its look direction. |
| Blocks and fluids | Break, place from the block palette, falling-block conversion, crop growth/harvest, drain/fill liquid, cobweb breaking, thaw, frost path. |
| Environment and presentation | Rain, thunder, clock advance, native sound, particles, bounded explosion. |

The mob-effect registry and applicable native attribute registry provide further
choices. Temporary attribute actions check the actual creature's attributes.
Damage source attribution retains the actor for ordinary and magic damage.
Exact swap destinations are collision-checked in loaded chunks; a failed second
move attempts to restore the first participant. Native interactions, resource
consumption and their normal success/failure remain owned by Minecraft.

## Item components and quality

`NexusItemComponentGenerator` keeps the original item type and checks existing
capabilities before changing durability, tool behavior, food/consumable/potion
components, equippable settings or repair materials. It can also add native
attribute modifiers, use cooldown, dyeable color, rarity and a translated name.
Equipment assets, allowed wearers and unrelated original fields are preserved.
It does not attach a food payload to an item lacking the corresponding native
consumable capability. An artifact drops as one item and has maximum stack size
one.

Each loot roll samples a fresh nominal strength budget. Item parameters, ability
parameters and native enchantment levels contribute to the displayed utility
estimate; cosmetic presentation does not. This is neither a percentage nor an
absolute score out of 100. Conditions, integer/native minimums and action limits
can make actual displayed quality differ from the sampled value. See
[Artifact quality](nexus-artifact-quality.md) for the distribution and migration.

## Special species and passengers

Every world has one selected special species, with a second present in roughly
half of worlds. The two species are distinct selections from the existing
zombie/skeleton/spider/husk/stray/drowned/piglin/blaze/witch pool. These slots
retain their seed-selected scale/stat and resource-loot policy. Ordinary native
mob drops are preserved; admitting a native mob to ecology does not turn every
member of that species into a special resource mob.

Special roots receive one through ten typed programs, with a geometric tail
favoring one. They can receive compatible native equipment in unused slots,
attribute variation and selected native properties. Existing variant equipment
and its mechanic markers are retained. The generator can build nested native
passenger graphs, including unusual combinations, with at most eight entities
and six generated rider levels. Native jockeys and generated riders share the
same graph budget, collision checks and loaded-entity limits. Each generated
rider receives its own saved program data. This does not imply arbitrary AI,
custom pathfinding or every possible native entity NBT field is generated.

## Entity selection and opt-in spawners

The user-selected expanded pool is implemented. A world selects a stable subset
of one through all eligible ordinary types, then adds its available special
slots. Eligible entries include serializable native mobs, supported native
projectiles and physical objects, and registered `gv2` variants. Explicit
exclusions cover player/corpse, fishing bobber, command minecart, mannequin,
painting, cushion, leash knot, ominous item spawner, displays, interaction and
marker entities. This is separate from the ordinary native biome spawn lists.

The shared factory prepares an unadded entity for managed ecology, generated
abilities and opt-in randomized spawners. Custom aliases use `MobSummons`
preparation so their requested variant is retained. Nonflying mobs search down
the already-loaded column for a fitting collision surface. Native flyers and
non-Mob objects/projectiles do not receive that ground adjustment. Mobs keep a
24-block minimum distance in managed natural ecology; non-Mob types have no
such minimum. A normal spawner's own nearby-player requirement remains native.

Randomized World Decay spawners and generated spawner minecarts opt in through
saved metadata. They use the same factories, broad entity pool and collision/
population limits. Their custom spawn rules permit all light levels and bypass
ordinary placement/environment restrictions. Ordinary unedited spawners retain
their native behavior. Already-saved randomized World Decay spawners gain the
opt-in metadata when restored.

Pool settings are fixed by world seed and entity type. Projectile families
include the native arrows, trident, thrown items/potions, fireballs, charges,
spit, pearl, shulker bullet and rockets. General launch speeds are 1-5; the large
fireball has its separately bounded rare speed/power behavior. Natural factory
trajectories choose random or aimed modes; typed projectile abilities use actor
look direction. Pearls require an available Mob owner, and shulker bullets need
a suitable target. Potion/cloud payloads can use a fixed or per-spawn native
potion, or a fixed/per-spawn generated effect. Rockets use native fireworks.

Objects include boats/rafts and chest variants, non-command carts, armor stands,
frames, crystals, items, orbs, falling blocks, TNT, lightning, fangs, eyes and
clouds. Container vehicles retain unopened native chest loot tables. Falling
blocks use native MODEL states without block entities or custom Polymer/shader
carriers; the generated fall starts above the spawn area. TNT/cart and orb
settings use bounded distributions. Eyes target native Nexus stronghold starts
without loading or searching chunks. Frames require a valid nearby support.

## Work and lifetime limits

Managed loaded entities are counted through entity load/unload events across
the dimension, with a global cap of 128 and a local cap of 32. Ordinary mobs
normally have a per-type cap of three; special slots/phantom dragons have one.
Persistent vehicles are rarer and have lower per-type caps: boats three, carts
two, spawner carts one, frames two. Managed items cap at sixteen, orbs eight,
clouds/TNT four, and other supported non-Mob families twelve. The natural
manager attempts at most two spawns every 200 ticks with eight position attempts.

Transient expiry is saved in entity tags and restored when the entity loads.
The cleanup queue processes at most sixteen expired entries per level tick;
boats, carts, frames, armor stands, crystals and mobs do not use that transient
TTL. Caused transient children inherit management so impacts do not leak an
untracked arrow/potion/cloud population. No chunk loads or global block/entity
scan are needed for managed accounting.

Ability dispatch permits at most two programs per actor/tick, with bounded
cooldown state. Entity selection walks loaded native spatial sections within at most 32 blocks,
retaining only the nearest eight matching targets. It has no 64-candidate
collection cutoff; dense crowds can increase the local query work. Explicit entity/projectile spawn actions create at most two native entities;
the separate fangs helper has a fixed upper bound of eight. Structural counts
do not increase with strength. Temporary attribute cleanup has a 1,024-entry queue and processes
at most 32 expirations per server tick. Block operations and collision reads
stay in loaded chunks. Explosions, searches and generated passenger graphs have
explicit work bounds rather than radii proportional to an unbounded rating.

## Current generation and presentation gaps

The schema is broader than the choices currently drawn by the generators.
`generateForMob` chooses only hit, hurt, equipped timer, death, jump and kill
triggers. Item effects currently draw living/hostile/player filters; Mob/any
filters exist in the execution schema but are not drawn by this generator.
Generated numeric durations are 20-300 ticks and generated search ranges are
2-12 blocks. Numeric duration and radius do not grow with quality. Native action
caps include impulse 4, projectile speed 5, explosion radius 4 and potion effect
amplifier 255. No quality-tier ceiling removes these per-action caps.

Item lore currently displays only the first three generated effect names,
although a program can execute ten. It does not expose complete position,
target, parameter and condition data. This is a presentation gap.

## Validation boundaries

The offline build and serial native probes are the verification entry points.
`scripts/java/NexusAbilityChecks.java` checks generated codec round trips,
compatible effects, count distribution and runtime heal/damage/cooldown,
projectile direction and attachment persistence. Ecology/object/projectile
probes cover their respective factories and native data. These are agent tools,
not extra player commands. A source change or passing build alone does not
establish that a current runtime/client check has passed; refer to the current
validation reports and the patch's final verification result.
