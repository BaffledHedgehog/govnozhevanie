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
Activating another forward portal in the same world reaches its same successor.

Rare native End gateways return to the Overworld. Their frame has the native
12-block geometry, using daytime-sky blocks in place of bedrock.

The engine runs in Java and compiles definitions through Minecraft 26.3 codecs.
It neither creates datapacks nor executes generated functions. Native prototypes
and block, item, entity, feature and enchantment catalogues come from the running
registries, replacing the reference generator's hardcoded 26.2 lists. Terrain's
custom-block whitelist is steel and the three sky blocks. Machines and other
custom blocks do not enter the terrain palette.

Compiled definitions and portal routes are saved atomically in
`<world>/gv2_nexus/chains.json`; native dimension chunks use normal dimension
storage. Definitions are restored before player login. Worlds open on demand,
save and close when idle, and reopen with their own clock. Native chunk tasks
perform generation; decoration only writes within its owning chunk.

Creating a world briefly runs the native configuration handshake for connected
clients so vanilla clients learn the new biomes, dimension types and enchantments.
Old chunk biome palettes are copied and repacked for the receiving registry width
without changing live chunk data. Obsolete player inventory packets are suppressed
during this handshake; the replacement player receives the full state on return.
PacketEvents uses its per-user registry rebuild path so Grim receives the current
dimension heights, enchantment IDs and biome mappings after reconfiguration.
New levels inherit the server's view and simulation distances.

Overworld strongholds retain their original placements and add lazy concentric
rings out to the square world boundary. Ring density stops decreasing beyond
30,000 blocks. Generation and Eye-of-Ender lookup use the same candidates and
preferred-biome resolution without loading chunks to enumerate distant rings.

Validation scripts run one isolated server at a time:

- `check-content-edges.py nexus`: native codecs, old numeric IDs, terrain whitelist
  and deterministic placement parity.
- `check-content-edges.py nexus-runtime`: real decorated chunks and portal rooms
  in all three geometries, native Eye lookup, clocks, loot and phantom sampling.
- `check-content-edges.py nexus-rings`: far ring membership, native locator path
  and native stronghold assembly, including the square world corner.
- `check-nexus-client.py [--sodium]`: a real client on a private non-input desktop,
  key insertion, runtime registry changes, chained portals, rare gateway return,
  old global biome palettes and framebuffer captures.
- `check-nexus-persistence.py`: restart the dedicated visual fixture world,
  verify saved links/clocks, reload data, and migrate old End rings.

These are internal fixtures, not gameplay commands. Compact results belong in
`validation/`; temporary worlds and probes never go into the mod or Git.
