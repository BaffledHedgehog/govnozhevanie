# World decay

Default scope: the Overworld. Distance is horizontal Euclidean distance from the
Overworld's current world-spawn position, not the player's bed. The Nether and
End retain their existing terrain rules. Structure frequency scaling is separate
and applies in every dimension. No deployment is implied by building this patch.

## Runtime and old chunks

* Meteors: one roll per non-spectator player per tick, using that player's distance.
  From 200,000 blocks the chance is `min(1, (distance - 30000) / 1000000000)`:
  ten times rarer than the initial implementation. A successful roll chooses a
  random suitable point among already loaded chunks within the server view radius
  around that player. Every point must itself be at least 200,000 blocks away,
  inside the world border and free of collision. No roll is made per candidate
  chunk. A native large fireball starts at Y=1000 and descends at approximately
  one block per tick (over forty seconds to sea level), with explosion power 250. Full-width
  integer serialization preserves that power through saving/loading; vanilla's
  signed-byte field would overflow. The projectile is persistently marked and
  never invokes the native power-250 detonation. Spawn plays
  `minecraft:entity.lightning_bolt.thunder` at volume 10000 only to listeners
  within 1000 horizontal blocks in the same dimension. Its audible origin is
  placed eight blocks along each listener's direction to the meteor, avoiding
  the vanilla sound's range limit for high-altitude sources.
  A detached Polymer magma block display has the apparent size of a three-block cube and the maximum finite
  `view_range`. All same-dimension players receive it independently of native
  projectile tracking. Each viewer receives a locally ticking perspective proxy that keeps the direction
  and apparent size of a three-block meteor while avoiding native fog/far clipping.
  Distant terrain occlusion and third-person parallax differ from a true remote mesh.
  Unloading or removing the projectile removes its displays.
  Perspective, fog and subpixel size still apply. At most 64 airborne displays
  can be spawned at once. There is no extra forced chunk loading.
* Thunder: native thunderstorm checks, rain, rods and game rules are retained.
  The native 100,000 random bound becomes
  `max(1, floor(100000 / (1 + distance / 10000)))`.
* Water to lava conversion is disabled in terrain generation and loaded-chunk
  processing. Existing lava remains untouched. The bounded, event-driven loaded
  chunk queue remains for distant bedrock removal; it does not scan or load
  unloaded regions. Completion retains the existing persistent attachment keys.
* Lazy container loot adds `floor(distance / 8000)` rolls to each root loot pool.
  Pool conditions, weights, functions and native container slot limits remain in
  force. Referenced nested tables do not receive the bonus a second time. Direct
  mob, fishing and block drops do not use this container-fill scope.

Expected meteor counts at 20 TPS, per player:

| Distance | Meteors/minute |
| ---: | ---: |
| 40,000 | 0 |
| 50,000 | 0 |
| 100,000 | 0 |
| 200,000 | 0.204 |
| 300,000 | 0.324 |
| 1,000,000 | 1.164 |
| 5,000,000 | 5.964 |
| 10,000,000 | 11.964 |
| 20,000,000 | 23.964 |
| 30,000,000 | 35.964 |

These are averages, not a timer or fixed quota. Multiple players sum their rates;
loading more chunks never increases an individual player's chance. An event with
no suitable loaded position is skipped. A low-priority worker prepares a pure
nominal 64-block-radius saucer (28 blocks deep at the center, shallow toward the
rim). The contour varies by direction, with anchored domain distortion,
multi-scale coherent floor relief and a narrow eroded fringe. This replaces
the former nearly radial profile that produced concentric stair-step rings.
A fixed 76-block candidate radius leaves room for outward-warped lobes without
clipping them to a circular wall; arrays and work stay bounded.
Only the server thread changes blocks: at most 768 writes / 8192 inspections
and a cooperative 2 ms budget per tick. Unloaded chunks are skipped; obsidian and
fluids are removed, negative-hardness infrastructure remains protected. Ordinary
block drops are suppressed rather than spawning hundreds of thousands of items.
Fluid ticks inside an unfinished crater wait for excavation. Up to four strikes
are queued; saturated impacts persist on the projectile and retry without a
native explosion. The planning worker expires when idle and stops with the server.

After the final excavation cell, a separately budgeted pressure wave flood-fills
collision-free, already loaded cells up to 80 blocks away. No exposure raycasts
are used. Each reachable living entity receives damage and knockback once;
sealed solid shelters block the wave. Entity scans and damage processing are
bounded as well. This is asynchronous preparation and incremental server-thread
application, not background writes into live chunks.

Shape references: LuckyTNTLib's
[ImprovedExplosion](https://github.com/SlimingHD/LuckyTNTLib/blob/5093f98503a89c2e568b6fe220ee113b99405148/src/main/java/luckytntlib/util/explosions/ImprovedExplosion.java)
uses different propagation lengths by direction; LuckyTNTMod's
[MeteorEffect](https://github.com/SlimingHD/LuckyTNTMod/blob/8940a1470a500fa21fb125d127b2f9a27f8a65cc/src/main/java/luckytnt/tnteffects/projectile/MeteorEffect.java)
has a solid inner volume and stochastic outer erosion. These principles are
implemented independently as a bounded, seeded geometry field. The library
itself is not bundled, and its synchronous world-reading/destruction loops and
entity exposure rays are not used.

## Generation

Jigsaw structures gain `distance / 5000` depth, with a deterministic fractional
roll to preserve the requested average. The size codec accepts values above the
vanilla depth-20 limit. Horizontal and vertical bounds grow by eight blocks per
extra iteration, up to 128; native structure-reference discovery remains valid.
The placer stops at 4,096 pieces, including inside a parent's expansion loop.
For depths above the old native ceiling of 20, it also bounds voxel-boolean work
deterministically: a collision grid
may not exceed two million cells, and a structure may spend at most 32 million
estimated cell visits. This prevents a pathological spatial merge from hanging
before the piece count limit is reached; it does not depend on wall-clock timing.
Non-jigsaw structures do not have a puzzle depth and keep their native layout.

Terrain uses the native density/aquifer pipeline, with additional seeded,
C2-continuous world-coordinate value noise across the whole build height.
Its dimensionless amplitude is `8 * (1 - exp(-distance / 40000000))`, multiplied
by a smooth gate that is zero through 20 million and reaches one at 22 million.
The perturbation scales with the absolute native density, so a weak native sky
density above Y=256 cannot form a stone shelf while the more negative band below
it remains empty. Only the upper 32 blocks have a smooth sky taper; a bottom
taper must not restore a solid vanilla floor. There is no Y=256 branch.
Native carving ellipsoid radii grow by 2% per 1,500,000 blocks, up to 16 times.
After 20,000,000 blocks, underground density gradually blends into a three-dimensional
island field; radial blending completes at 40,000,000 blocks. Vertical blending
covers 32 blocks below sea level + 8. Deep island voids are air rather than a
continuous lava floor. The build-limit envelope remains; there is no restored horizontal
vanilla floor or uniform negative cave-density offset producing an air slice.
Before that transition, a smooth, height-bounded surface component increases terrain amplitude
and sharpness. It affects at most 32 blocks below sea level, never the deep floor or high sky,
and fades into volumetric noise between 20 and 22 million. An immutable seeded coordinate warp (at most 256 blocks) locally enlarges or
shrinks Overworld biome patches; native generation and biome locators share the mapping.
The Nether and custom preset palettes retain their biome sampling. All growth is continuous.
Existing terrain is not regenerated or retroactively reshaped; other decay thresholds are unchanged.

Ordinary feature ore deposits roll once per native feature attempt beyond
50,000 blocks. TNT chance is `min(1, 0.01 + (distance - 50000) / 1000000)`, i.e.
one initial percent plus one percentage point per 10,000 blocks. Geometry and host
checks remain native. The custom surface deposit uses one roll for its connected
patch. Large noise-generated iron/copper veins have no discrete feature identity;
they share a deterministic roll per 512x128x512 geological cell. Filler rock stays
rock. Generation wrappers hold only immutable lexical scopes and write no
additional chunks.

## Structures and inhabitants

Structure frequency has the continuous target multiplier
`1.5^(distance / 100000)`: 1.5 at 100k, 2.25 at 200k, 3.375 at 300k.
All native structure placement types use the same deterministic candidates in
generation and `/locate`, including the asynchronous locator and exploration maps.
Random-spread placement first increases its native frequency up to one, then
adds sites inside its original grid cells. Biome requirements, exclusion zones,
structure interactions and native minimum separation remain in force. Thus the
actual rate saturates at the available spacing; the target is not a promise of
unlimited overlapping structures. There are at most 16 subcells per axis.
Strongholds retain the native ring range and preferred biomes; their shared
cached ring list gains deterministic sites, with at most 4,095 additions.
The immutable origin is captured per dimension's generator state: world spawn
in the Overworld, converted by the dimension coordinate scale elsewhere.

At 200k, a plains village's depth limit is 46 instead of 6, but its spatial limit
is still 128 blocks from its start. Approximately 256 blocks across is a bound,
not an expected diameter: terminated pools, collision and work budgets can end a
village much earlier. Existing villages are not rebuilt.

Ordinary block spawners mutate with probability `min(1, distance / 400000)`.
The chosen registry mob type is uniform across all native mob categories,
including villagers, golems and bosses. Non-mob entities are excluded. Both light
ranges become 0..15 and mob environmental-obstruction rules are bypassed; native
solid collision, player activation range, delays and population limits remain.
The selected type and migration flags persist. Trial spawners are untouched.

Beyond 300,000 blocks, template/generated village inhabitants become persistent
zombie villagers with 150 health, double movement speed, triple attack damage and
triple jump strength. Existing naturally zombified template inhabitants get the
same stats. Vanilla fire immunity and zero burning-time attribute prevent fire
damage; sunlight ignition and the fire overlay are disabled. Reapplying saved
modifiers neither stacks bonuses nor heals an injured mob. The lost engineer is
excluded. `/summon gv2:rotten_villager` guarantees the variant.

## Validation

`WorldDecayRulesTest` covers thresholds, rates, bounds, negative coordinates and
continuity. `python scripts/check-content-edges.py world-decay` uses one reusable
test dimension and one distant footprint under the existing two-CPU/2-GB fixture.
It samples native vertical density/aquifer profiles spanning 1,024 blocks at seven
distances without loading those chunks, and verifies native terrain/ore/fluid and
bedrock output, meteor data and save/load, reentrant old chunk migration and
Ledger scope, root and nested loot, spawner persistence, trial exclusion, attributes,
template entity replacement and actual native jigsaw depth/radius. It restores
owned blocks, entities, attachments and force tickets, then saves world/Ledger.
