# Nexus mob generation

Special summon slots choose from all serializable registered entities whose actual
native class is `Mob`, plus registered custom summon variants. This includes
passive animals, villagers, aquatic mobs, flyers and bosses. Corpses and the
special aliases themselves are excluded. The catalog is inspected once; each
level saves its two distinct selected IDs in `nexus_special_species` SavedData.
Only one or two slots participate in natural ecology, according to the existing
world rule. The explicit second summon alias remains available in a one-slot world.
Custom aliases run their existing NBT preparation before the special marker is
added. Existing saved entities retain their class, tags, native NBT and programs.

Generated native traits currently cover these families:

- Registry variants: cats, wolves, frogs, cows, pigs, chickens and villagers.
- Native variant/color components: sheep, shulkers, collars, foxes, axolotls,
  horses, llamas, parrots, rabbits, tropical fish, salmon and mooshrooms.
- Ageable animals can be young; horses vary temper; pandas vary both genes and
  use the native gene-to-attribute update.
- Slimes/magma cubes vary native size; phantoms vary native phantom size.
- Villagers vary native profession, level and corresponding minimum experience.
- Zombies vary door-breaking capability; raiders vary raid participation.
- Withers can receive a brief native spawn charge. Dragon battle references,
  phase state machines, death sequences and boss targeting remain native.
- Shared modules vary attributes, compatible equipment, left-handedness,
  supported environmental properties and saved active/passive ability programs.

Each generated mob saves one of three tactical roles. A normal entity-load hook
restores its goal once after reload. Passive mobs retaliate against an attacker;
hostile mobs use their existing target. Native ranged attackers call their own
ranged attack implementation. Ground mobs use their existing navigation, flyers
use their existing movement controller, and aquatic navigation does not pursue a
dry target. One role creates distance, one pursues more quickly, and the default
role approaches normally. Creative/spectator players and vehicle mates are
excluded. Boss tactical goals never replace their movement phase control.
Native goals and brains remain installed; this does not randomize every native
brain memory, breeding rule, raid wave or boss phase.

Ability counts use a geometric tail with no gameplay count cap. Equipment and
traits use native NBT persistence; tactical roles and programs use Fabric
persistent attachments. Passenger generation remains structurally limited to
eight entities and six additional riding levels, and every new rider receives
its own generated traits and programs. Ordinary mobs keep their native loot;
the special-slot loot policy is unchanged.

Validation sources: `NexusSpecialMobsRulesTest` checks catalog-size-independent
selection and reachability. `NexusMobTraitsChecks` is a serial server fixture
covering complete catalog membership, native family/boss NBT round trips,
custom variant marker preservation, and actual passive retaliation damage.
