# Nexus worlds

Combine an Eternal Source and a Distorted Eye to craft a Nexus Key. Twelve keys
in a normal stronghold's portal frames open a persistent new world. A mixed ring
of ordinary eyes and Nexus keys never activates. Existing inactive End rings lose
their ordinary eyes as their chunks load; active End portals remain intact.

Every Nexus world has its own seed, terrain, biome palette, clock, features,
carvers, structures, loot and generated enchantments. Its strongholds contain
partially keyed portal rooms leading to the next world. A distinct deterministic
placement and a guaranteed candidate biome make these rooms findable in every
terrain geometry. Ordinary Eyes of Ender locate them through the native locator.
Each forward portal reserves its own successor at one greater depth; reusing
that same portal keeps its saved destination.

Rare native End gateways return one level along that world's own branch. Only
first-level worlds return to the Overworld. The saved source endpoint identifies
the exact parent portal, including distinct siblings and portals at identical
coordinates in different parents. The reverse index is rebuilt from saved routes
on startup; no search through worlds or chunks is needed to choose the parent.
The destination opens lazily if idle. Arrival searches exposed dry ground near
the portal's X/Z asynchronously, with at most twelve candidate chunks, one at a
time, and temporary tickets released on completion. It ignores the portal's old
underground Y, excludes portal apertures, requires a solid safe floor and two
clear body blocks, and clears falling velocity/distance. If the bounded search
finds only water or void, the existing bounded terrain-outcrop repair supplies
safe ground without replacing player blocks. Their frame retains the native
12-block geometry, using daytime-sky blocks in place of bedrock.

The engine runs in Java and compiles definitions through Minecraft 26.3 codecs.
It neither creates datapacks nor executes generated functions. Native prototypes
and block, item, entity, feature and enchantment catalogues come from the running
registries, replacing the reference generator's hardcoded 26.2 lists. Terrain's
custom-block whitelist is steel and the three sky blocks. Machines and other
custom blocks do not enter the terrain palette.

Legacy worlds select one of 256 terrain combinations: 64 geometric families and
four connectivity operators (solid mass, shell, complement and carved mass).
Families include spirals, double helices, toruses, planetoids, gyroid and Schwarz
surfaces, bounded fractals, grids, layered terraces, exaggerated mountains,
stretched/Far-Lands-like terrain and deliberately independent chunk columns.
Only the latter chunk-based families deliberately introduce chunk seams. Other
fields use absolute coordinates and remain independent of chunk/worker order.

New version-2 profiles use a saved biome atlas. The 80% Overworld-fork branch
retains native biome colors and vegetation while selecting geometry
from the full pool, including grids, fractals and floating shapes. The other
20% use wild palettes with the same geometry pool. Biome count is uniform from
2 through 100. Every biome has its own saved landform parameters; wild biomes
receive distinct surface-material pairs. All biomes also have distinct
three-rock geological palettes. Forks preserve recognizable native
surfaces (grass, sand, snow, podzol, etc.) rather than recoloring those biomes.
Biome scale varies logarithmically from 128 to 3072 blocks. Atlas version 3
blends landforms only in narrow bands around warped biome boundaries. Outside
those bands it evaluates one landform; biome count does not multiply the work.
It adds 100 fractal formula families and 200 source-inspired native recipes to
the original fields, plus eight new geometric families. Source recipes adapt
geometry ideas with bounded fields and CSG rather than bundling external mods.
See the [formula catalogue](nexus-fractal-catalog.md) and
[source catalogue](nexus-generator-sources.md).

Each atlas has 2 through 30 cave floors with independent seeds, clearances,
biome offsets and eight hall/tunnel patterns. Ninety percent of newly created
dimensions have a total height of 384 blocks; the remainder use varied heights.
Atlas versions 2 and 3 use narrower, vertically warped cave fields and a lower
support body so cave carving does not erase the selected upper-world geometry.
Version 3 changes the caves to volumetric fields and removes height-domain water
sheets; local decoration still places bounded water and lava basins.
Only the nearest cave floor and its two neighbors are sampled. Curved vertical
shafts connect floors. Atlas versions 1 and 2 use individual water tables; version
3 instead decorates shallow floor-local beds and small water/lava basins without
height-domain water sheets. Chunk-local decoration also adds moss, luminous
crystals and ruins. Tilted, gently warped geological bands run through the native
material pass. Rare smooth-edged anomalous regions fold the local landscape
inside otherwise familiar worlds.

Structure types independently select placements from dense small-ruin settings
through rare large complexes (8 to 320 chunks between candidate placements).
Jigsaw depth and extent vary independently between types. Procedural complexes
have 3 to 16 different room templates. Native fixed buildings retain their doors,
loot and original geometry but can form complexes of 1 to 4 buildings; the
complex uses native pieces and stays inside the native reference-search range.
Piece count, room dimensions and reference extent remain bounded.

Profile version 1, atlas versions 1 and 2, and all saved compiled definitions
retain their old generation. The atlas version is stored explicitly with the
density and biome source; existing worlds never silently change their terrain
after an update.

Bad Apple worlds use continuous signed-distance silhouettes combined with 3-D
seeded noise in the native `final_density` function. Their islands, coastlines
and voids form the frames; no image is painted with blocks after generation.
The immutable 48-frame source and its reproduction instructions are documented
in [terrain media](nexus-terrain-media.md). Density settings are saved with the
compiled world definitions. Existing worlds retain their original definitions.

Custom sky blocks use the mod's post-process material pipeline. The current
shader source passed the real Sodium client capture suite on build
`c7239392a8db96f66f93c6cf20c4cbb2ca78cd4309357e446017b40d4dc2e19b`; the
report covers day/night matching, Nether panels, ordinary terrain, celestial
panels, orbit stability and star visibility. Earlier vanilla and Sodium runs
cover other renderer paths. Voxy 0.2.20-beta loads built-in LOD shaders from the
mod classpath, not Minecraft's resource manager, so a normal resource pack
cannot override them. The optional `voxy-compat` client module redirects those
reads through the active resource manager and preserves sky sentinels through
Voxy's fog/fade composite. It targets Voxy 0.2.20-beta; the server resource pack
provides its shader include. The real Voxy client check passed at 15.8–16.4
chunks with a four-chunk native view: all four sky materials matched native
same-ray references exactly, both day and night, including after pack reload.
The target chunks were absent from the native client chunk cache during LOD
captures. See [Voxy compatibility](voxy-compat.md) for the optional client JAR.

Arrivals load at most 12 candidate chunks asynchronously, one at a time, and
inspect exposed terrain for a dry solid floor and two clear blocks above it.
Sparse worlds contain small natural landing landforms; their generation-only
walkable cores stay within the owning chunk. No new world relies on a floating
obsidian arrival pad. Saved landings are rechecked if obstructed. Only legacy
worlds without the new density may receive a bounded rounded outcrop if their
old terrain offers no safe surface; existing waterlogged/solid blocks survive.

Compiled definitions and portal routes are saved atomically in
`<world>/gv2_nexus/chains.json`; native dimension chunks use normal dimension
storage. Definitions are restored before player login. Worlds open on demand,
save and close when idle, and reopen with their own clock. Native chunk tasks
perform generation; decoration only writes within its owning chunk.

Each dimension also saves one spawn pool as a `govnoshevanie2:spawn_pool`
definition. Normally it contains 20 to 50 entries drawn with replacement from
the available native mobs, supported objects/projectiles and custom mob aliases.
A five-percent branch includes the entire eligible catalogue. The first special
slot and the available second slot are included in the world pool. Each entry
has its own variant seed, so repeated IDs remain distinct entries rather than
being merged into one species configuration.

Every biome saves indexes into that same world pool: normally 3 to 12 entries,
or the full world pool in a ten-percent branch. Both native-palette forks and
wild biomes use these subsets. Native biome tables contain the subset's native
Mob IDs in their native categories; repeated IDs add weight. MISC mobs, aliases,
objects and projectiles use the bounded managed director. Its selection checks
the actual spawn biome again after placement. Pool metadata is installed before
the level opens; generation workers only read immutable definitions. Saved pools
restore their IDs, entry order, variant seeds and biome indexes after restart.

Managed entities keep their cohort seed in native entity tags. Procedural
special-mob traits, abilities and equipment use a separate deterministic random
stream without reseeding native AI. Ordinary native mobs retain their normal
spawn initialization and drops; native table weights do not turn every vanilla
mob into a procedural special mob. A dimension still has only one or two chosen
special species, even when several pool entries vary those species. Native and
ability-created passengers or impact successors follow their existing mechanics
and bounded graph/population checks rather than becoming new biome pool entries.

Duplicate entries share the existing cap for their ID. Managed scheduling keeps
one living-mob lane and one object lane, loaded-chunk placement checks and graph
limits. Boss rarity is decided once per selected lane or native spawner cycle,
so placement retries do not erase it. Generated spawners select from their
current biome subset and store the chosen seed. Moving spawner carts reselect
when their saved entry no longer belongs to the current biome; a cart with no
eligible contents stays idle. Stronghold silverfish spawners retain the native
silverfish exception. Explicit artifact summons can still use the full catalogue.

The procedural trait layer covers all 90 native Mob classes and 13 eligible
custom aliases. Supported native components vary coats, colors, sound variants,
fish patterns and similar family properties. Native setters handle meaningful
age, size, genes and family flags. An explicit family whitelist handles fields
without public setters through one complete native save/load snapshot. It
preserves identity, passengers, existing inventories, brain state and technical
timers; custom variants keep their overridden mechanics. The detailed field
inventory and exclusions are in [mob NBT coverage](nexus-mob-nbt-coverage.md).

Generated special-mob equipment comes from the registered items and current
enchantment registry. Native species, slot and weapon checks select usable gear;
existing variant weapons and occupied slots are preserved. Supported native
enchantments, item components and mob-compatible ability programs supply the
variation. Unsupported player-only actions are filtered or replaced with a
usable mob action. Equipment drop probabilities remain explicit native slot
values; this does not replace ordinary native species loot with special loot.

Activating a ring only saves its destination profile and opens a static 3x3
Mandelbrot material display. It does not publish registries or reset clients.
Players already standing in the aperture must step out before using it.
The shader shows only boundary zooms; camera angle, distance, FOV and the running
clock control zoom, rotation and pan. A single shared numerical texture holds
64 double-precision Mandelbrot fields from zoom 240 to 1e12. Offline generation
uses the original escape/orbit-trap formula; clients blend neighboring levels
with eight texel reads, without escape loops or FP64. Circular phase vectors
retain the live monochrome animation and interpolate smoothly across phase
wraps. Small patterns are filtered rather than recomputed per screen pixel.
The paletted data texture is 3584²; the tested item atlas remains 4096².
`scripts/bake-nexus-portal.py` regenerates it, and
`scripts/check-nexus-portal-performance.py` compares it with the original shader.
The alpha-only transparency pass handles coverage without evaluating the field.
The first actual entry compiles that saved profile and runs the native
configuration handshake only for the entrant. Other players keep their current
player, world and chunk cache. Each connection retains the exact registry snapshot
captured by its native synchronization task. A stale receiver catches up only
before it receives data needing newer registry entries, for example enchanted
gear brought from that world. A native play-codec preflight covers registry holders
in inventories, equipment, metadata, recipes, effects, damage and other packets;
numeric tag payloads are checked explicitly. Unsafe packets never reach the wire.
Native rejoin restores authoritative inventory/world state; chat is deferred during
the handshake in a bounded queue. If publication raced configuration, the client
retains the delivered version and performs a follow-up catch-up rather than being
incorrectly marked current.
Old chunk biome palettes are copied and repacked for each receiving registry width
without changing live chunks or shared packet bytes. Repacking happens in the
native stream-codec buffer getter, after AntiXray's original readiness queue;
block/fluid counts and obfuscated block bytes are preserved exactly. Biome-only
updates follow the same rule. Obsolete player inventory packets are suppressed
during this handshake; the replacement player receives the full state on return.
PacketEvents uses its per-user registry rebuild path so Grim receives the current
dimension heights, enchantment IDs and biome mappings after reconfiguration.
New levels inherit the server's view and simulation distances.

Server levels expose the current published registry access for item/container
serialization. Existing enchantment entries match fresh references by their full
registry key, including mutable upgrades, so a publication neither hides a
vanilla level nor duplicates the same enchantment. The native player inventory
file is checked after the client returns to the Overworld. Chunk packet repacking
uses the container's actual global storage width, including a global container
whose contents were reduced to one biome; local palettes require no copying.
Derived biomes inherit their native prototype tags, including after restart.

Generated frame visuals are reconciled from the existing deferred chunk-load
queue after FULL integration; they are never found by a recurring world scan.
Inserted keys have full display brightness even in dark dimension palettes.

Overworld strongholds retain their original placements and add lazy concentric
rings out to the square world boundary. Ring density stops decreasing beyond
30,000 blocks. Generation and Eye-of-Ender lookup use the same candidates and
preferred-biome resolution without loading chunks to enumerate distant rings.

Validation scripts run one isolated server at a time:

- `check-content-edges.py nexus`: native codecs, old numeric IDs, terrain whitelist
  and deterministic placement parity.
- `check-content-edges.py nexus-atlas`: 10,000 profile distributions; native
  codecs and real FULL chunks for fork/wild, 2/100 biomes and 2/30 cave floors;
  distinct geology, native fixed-building complexes and exposed safe arrival.
- `validation/nexus-arrival-regression.json`: saved profile 12 and its 161 compiled
  definitions replayed in an isolated fixture; after the snow-overlay scan fix,
  arrival was found at (47, 258, 74) in one server tick. The fixture saved cleanly.
- `check-content-edges.py nexus-runtime`: real decorated chunks and portal rooms
  in all three geometries, native Eye lookup, clocks, loot and phantom sampling.
- `check-content-edges.py nexus-terrain`: real FULL chunks for eight geometric
  families, surface arrival, obstructed saved landings and preservation of
  pre-existing forced chunks.
- `check-content-edges.py nexus-rings`: far ring membership, native locator path
  and native stronghold assembly, including the square world corner.
- `check-nexus-client.py [--sodium]`: a real client on a private non-input desktop,
  key insertion, runtime registry changes, chained portals, rare gateway return,
  old global biome palettes and framebuffer captures. Portal captures cover four
  yaws at FOV 35/70/110, distant, oblique and grazing views in both the Overworld
  and Nexus; rendered inserted-key models are counted on the client.
- The portal matrix also captures a 15-degree yaw sweep at fixed FOV, for its
  strong camera-turn zoom/rotation and monochrome palette.
- `check-content-edges.py nexus-rewards`: real vanilla/special mob loot rolls,
  stored-enchantment artifact books, native action loot/callbacks/cooldowns,
  saved reward migration and all registered Mob summon aliases.
- `check-nexus-grim-registry-context.py`: Grim stays enabled while a real client
  moves generated enchanted items and ordinary loot through a chest, before and
  after a second world's registry publication and after reconnect. The server
  checks the connection registry context and item conservation.
- `check-nexus-persistence.py`: restart the dedicated visual fixture world,
  verify saved links/clocks, reload data, and migrate old End rings.
- `check-nexus-spawn-pool-persistence.py`: two separate native JVMs prepare and
  restore complete fork/nonfork definitions, comparing saved pools, installed
  metadata and every biome's native spawn membership and duplicate weights.
- `check-nexus-client.py --terrain-gallery --sodium`: real overhead and side
  framebuffer captures of a density-generated Bad Apple island world.
- `check-nexus-client.py --atlas-gallery --sodium`: native adjacent-biome and
  cave-floor framebuffer captures with a bounded 49-chunk ticket area.

These are internal fixtures, not gameplay commands. Compact results belong in
`validation/`; temporary worlds and probes never go into the mod or Git.

See the [26.3 entity and summon list](nexus-entity-types-26.3.md) for registered
entity types, dimensions, and Nexus special summon aliases.

## Local cave forms

New chunk decoration has 100 terrain forms: 20 geometric families with five
different size/height presets each. These use the actual solid material at their
floor or ceiling anchor. Existing columns, patches and small ruins retain their
independent broad feature-material choices.

| Variant IDs | Geometry |
| --- | --- |
| 0–4 | Rounded half-ellipsoid boulders |
| 5–9 | Asymmetric angular boulders |
| 10–14 | Conical floor spikes |
| 15–19 | Three-spike stalagmite clusters |
| 20–24 | Diamond-section stalactites |
| 25–29 | Three-spike ceiling clusters |
| 30–34 | Solid rectangular cubes and towers |
| 35–39 | Stepped rock pyramids |
| 40–44 | Lintel arches |
| 45–49 | Four separate corner pillars |
| 50–54 | Eroded pedestals with broad caps |
| 55–59 | Annular rock towers |
| 60–64 | Cross-shaped buttresses |
| 65–69 | Sloping narrow ridges |
| 70–74 | Joined fans of three needles |
| 75–79 | Hollow domes |
| 80–84 | Leaning crystal-shaped rock clusters |
| 85–89 | Stacked plates on a central spine |
| 90–94 | Round enclosed shallow/deep pools |
| 95–99 | Cross-shaped enclosed shallow/deep pools |

World, biome and cave seeds choose a coherent four-form local catalogue. Some
biome/layer combinations omit these forms; other combinations attempt one in
five chunks. A form is skipped if its natural floor/ceiling supports or available
height do not fit. Masks extend at most six blocks horizontally and twelve
vertically, with every write inside the owning chunk. Pools require natural
solid ground below their entire footprint and receive complete rock bottoms and
rims before native water/lava ticks can run. No block entities, extra tick scans,
neighbor chunk loads or cross-chunk writes are introduced. Existing generated
blocks remain in place.
