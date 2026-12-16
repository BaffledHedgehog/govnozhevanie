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

The current schema contains **149 event names, 75 serialized kinds, 16 position
modes, 11 target modes and 15 entity filters**. Event names include contextual
variants and timer scopes; they do not represent 149 independent native hooks.
For example, `hurt_fire` refines successful damage handling, and `tick_water`
checks the owner's state during paced passive dispatch. The exact event sources,
carrier rules and capability checks are in [Trigger catalogue](nexus-ability-triggers.md).
A player interaction hook does not imply that a mob can perform that interaction.

Generation draws one effect 80% of the time, two effects 15% of the time, and
three or more effects in the remaining 5%, with a geometric tail and no configured
effect-count ceiling. The position, target, action,
registry choice, strength, duration, count and activation conditions provide a
large compositional space. This is not a catalogue of 100,000 pre-authored or
individually tested abilities. Many different programs share the same native
primitive; their targets and parameters determine the resulting behavior.

| Part | Implemented choices |
|---|---|
| Position | Self feet/eye, aimed block, supplied hit point, direct target position, nearby living target, random ring, local offset, above/below, owner, behind/left/right, velocity and vector to target. |
| Target | Self, direct with nearby fallback, nearest/all/farthest/random filtered entities, block, point, owner, vehicle and passengers. |
| Entity filter | Living, Mob, hostile, player, any, ageable, shearable, neutral, leashable, animal, tamed, undead, projectile, item and vehicle. |
| Conditions | Chance, owner health fraction range, minimum event amount, and an optional sneaking/wet/burning/airborne flag. |
| Parameters | Strength, duration, range, radius, count and offsets use rare upper tails. Large searches and repetitions are paced across ticks. |

Block actions require a block target. Entity actions do not accept a block or
point target. Moving a block uses its native falling-block representation rather
than an entity-motion call on a block. Direct-target generation is limited to
events that can carry an entity; missing direct targets use a nearby fallback.
Items receive only trigger names compatible with their native capabilities.

## Action families

The 74 primitive kinds are grouped below. An additional serialized dispatcher
selects [200 composed active actions](nexus-active-actions.md). Convenience kinds such as slow fall
and shield apply native effects; they are not extra custom status-effect types.

| Family | Kinds |
|---|---|
| Health and survival | Heal, set health, normal/credited magic damage, ignite, extinguish, freeze, air, food/full feeding, saturation, exhaustion, XP, repair, item damage. |
| Motion | Push, pull, launch, dash, teleport, swap, look, blink, vortex, invert/stop motion and look-directed velocity. |
| Creature state | Native effect/removal, remove all effects, additive/multiplicative temporary attributes, slow fall, shield, absorption, glow, blindness, weakness, speed, fire-resistance removal, anger, age, love, shearing, mounting/dismounting and leash/unleash. |
| Native entities | Supported projectile, allowed entity/custom variant, item, lightning, evoker fangs. Projectile abilities set the actor as owner and launch along its look direction. |
| Blocks and fluids | Break, place, transmute, falling-block conversion, crop growth/harvest/replant, fertilize, drain/fill liquid, cobweb breaking, thaw, frost path. |
| Environment and presentation | Rain, thunder, clock advance, native sound, particles and queued damage/knockback explosion. |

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
absolute score out of 100. Conditions and integer/native minimums
can make actual displayed quality differ from the sampled value. See
[Artifact quality](nexus-artifact-quality.md) for the distribution and migration.

## Special species and passengers

Every world has one selected special species, with a second present in roughly
half of worlds. Two distinct IDs are selected from all serializable registered
native Mob classes and registered custom summon variants. The level saves this
selection; it includes passive animals, villagers, aquatic mobs, flyers and bosses.
Corpses and the special aliases themselves are excluded. These slots
retain their seed-selected scale/stat and resource-loot policy. Ordinary native
mob drops are preserved; admitting a native mob to ecology does not turn every
member of that species into a special resource mob.

Special roots receive one or more typed programs, with an uncapped geometric tail
favoring one. They can receive compatible native equipment in unused slots,
attribute variation and selected native properties. Existing variant equipment
and its mechanic markers are retained. Native family traits and three saved
tactical roles are described in [Mob traits](nexus-mob-traits.md). The generator can build nested native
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

Ability dispatch has no two-program-per-tick limit. Large effect lists, repeated
spawns, target groups and long searches enter a fair resumable queue, with 256
work units per level tick. That quota delays completion rather than truncating
effect counts, targets or radius. Loaded entity IDs are indexed through load/unload
events; queued queries retain a cursor rather than materializing an unlimited list.
Explicit artifact spawns bypass natural ecology caps and transient expiry.
Temporary attribute cleanup processes 32 expirations per tick without a queue-size
ceiling. Reentrant trigger dispatch is guarded against immediate recursive chains.

Collision reads and operations stay in loaded chunks; abilities never force
generation. The custom explosion damages and pushes exposed living targets,
testing obstruction incrementally; it does not destroy terrain. Artifact fireballs
save their impact parameters, and fangs retain generated damage. Long fire
durations use supplementary integer persistence instead of vanilla's short tag.
Pending jobs are runtime state and do not resume after server shutdown. Native
passenger graph budgets remain separate from artifact numeric magnitude.

## Rare values and native representation

`NexusRarity` uses a Lomax tail, `P(X>x)=(1+x/scale)^(-tail)`, for positive
numeric parameters and a geometric tail for counts. Repeated zero random words
extend the tail instead of introducing a fixed maximum from one uniform double.
High values become rapidly less likely; there is no configured quality, impulse,
speed, radius, duration, amplifier or generated-program tier ceiling. Native
integer/float/double representations and valid world coordinates remain finite.
Natural food/hunger, collision rules and other native mechanics still apply.

Server status amplifiers retain full nonnegative integers. Native clients clamp
their effect instances to 255 and apply their own attribute ranges. Item potion
components therefore use a reversible Polymer projection: safe client preview,
full original server contents and visible numeric lore. See [High amplifiers](nexus-high-amplifiers.md).
This does not establish client prediction or anticheat compatibility at huge speeds.

Lore shows activation, cooldown, chance and relevant conditions, followed by up
to three short effect lines. Instant effects omit irrelevant durations. Additional
effects are counted; the complete saved program still executes. Existing artifact
lore is refreshed during normal inventory/menu handling. Minecraft's 256-line
format also limits available presentation space.
The system does not generate arbitrary native brains, every NBT field, or
interpret legacy command functions.

## Validation boundaries

The offline build and serial native probes are the verification entry points.
`scripts/java/NexusAbilityChecks.java` checks generated codec round trips,
compatible effects, count distribution and runtime heal/damage/cooldown,
projectile direction and attachment persistence. Ecology/object/projectile
probes cover their respective factories and native data. These are agent tools,
not extra player commands. A source change or passing build alone does not
establish that a current runtime/client check has passed; refer to the current
validation reports and the patch's final verification result.
