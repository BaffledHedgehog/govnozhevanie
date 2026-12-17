# Nexus structure tags

Each Nexus compiler rebuilds structure tags from its ordered compiled definitions,
including when restoring definitions saved with a world or reloading resources. No random inputs, structure
placements, or saved definitions are changed.

- `#minecraft:stronghold` includes vanilla's stronghold and every Nexus structure
  whose native type is `minecraft:stronghold`, including wrapped cluster sources.
- `#govnoshevanie2:structures` contains structures across all compiled Nexuses.
- The first, second, and subsequent compiled structures receive
  `#govnoshevanie2:structure/1`, `#govnoshevanie2:structure/2`, and so on.
  These shared tags collect the corresponding ordinal from every Nexus.
- Each Nexus profile also gets the matching profile-scoped tag
  `#govnoshevanie2:nexus/<profile-id>/structure_tag/<ordinal>`.

The ordinal order is the order of `STRUCTURE` definitions in the persisted compiler
array. The stronghold and jigsaw definitions follow the generated random structures,
so their ordinals remain stable across a save and restore.

Relics can roll three active structure abilities: locate (reports coordinates and
distance), approach (travels up to its displayed distance toward the result), and
direct travel. They store a structure tag, not a single structure ID. Generation
draws tags only from structures placed by the current dimension's generator,
including native tags. A program has at most one structure operation, avoiding
competing searches while retaining its other rolled effects. Approach distance
has a practical 64-block minimum and grows with its rolled power. Tag and distance
are visible in lore. Native loot rolls and generated object/frame relics supply
their real dimension context.

Search uses the existing bounded locating pool, the native Eye-of-Ender placement
search radius (100), its 60-second timeout and one pending request per player.
Unknown or foreign-only tags fail before submitting work. Disconnect, death and
world unload cancel pending work; removing the item prevents a late result from
teleporting the player. Current server tag holders are resolved by key, so an
earlier registry snapshot in a loaded level cannot hide newly restored tags.

Travel prepares chunks asynchronously through the shared arrival helper, first
looking for a safe floor near the structure's locate altitude, then exposed ground.
It requires two clear body blocks, excludes portal apertures, clears falling
motion and respects the world border. Empty/water-only destinations retain the
helper's bounded terrain-outcrop fallback. Arrival tickets are temporary.

Native structure placement also compares biome-holder identity. Reopened Nexus
generators therefore use their saved structure palette's biome holders, preserving
the biome IDs, order, terrain and seeds while preventing native placement filtering
from discarding all structures after another profile's registry publication.

`scripts/check-nexus-structure-relics.py` verifies two profiles, all tags, all three
native asynchronous action paths, stale-result rejection, 8192 generated abilities
and actual restart restoration in an isolated saved world.
