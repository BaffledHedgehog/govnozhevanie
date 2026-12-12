# Nether roof terrain

Low terrain is native bedrock up to 15 blocks above Y127. Stateless world-coordinate
noise produces hills and plateaus without chunk seams. Separately seeded, rare
tapered spikes keep a fixed shape and can reach the last buildable block.

A chunk attachment records the generated columns and their current tops. A
one-time load/generation pass fills empty columns and safely displaces contacted
objects above the new surface. Engineer-house blocks at Y127 and below remain
intact, with terrain above their roofs. The v4 backfill repairs v3 columns,
including mushrooms at Y127 over bedrock Y126 and at Y128 over bedrock Y127.
Temporarily blocked loaded chunks enter a deduplicated retry queue; unloading
releases the retry entry. Existing wave crests above the static baseline retain
their real height and ownership during migration. Player edits below the roof are not regenerated.
The designated shaft is cleared through the build limit and excluded from motion.
Previously blocked lower shafts retain their existing player edits. Containers
in a shaft prevent destructive backfill.

Chunk-load/generation callbacks only carve the local shaft and enqueue terrain
work. Resumable initial fills run at the end of level ticks with a two-millisecond
budget including selection. Direct 3x3 lookups prioritize roof viewers, with one
FIFO turn every fourth tick. Unloads discard pending work. Block updates use the
normal client/light synchronization path because delivery can already have occurred.
Entity-load rescues are deferred too. Their collision view resolves resident
chunks directly, checks the native one-block sweep halo, and rejects unavailable
neighbors instead of synchronously waiting on C2ME's chunk-accessibility future.

Low terrain samples coherent three-dimensional noise at server-clock phases
five ticks apart. One low-priority worker receives copied primitive arrays;
it never reads or mutates a live world. Pending phases are coalesced rather
than queued indefinitely. The nearest nine chunks receive priority, followed
by a rotating selection of loaded chunks within 128 blocks of roof viewers.
Creative players participate. No chunks are loaded for wave calculations.
When the last roof viewer leaves, pending and ready phases are discarded;
loaded or forced chunks stop moving even if players remain underground.

Applying changes uses a five-millisecond main-thread budget and advances each
column at most one block per step. Only generated bedrock can be lowered.
Before a rise, a bounded movement plan validates displaced blocks, paired
containers, inventories and entity destinations. Containers detach before
replacement, open menus close, scheduled block ticks move, and native player
position packets synchronize the lift. The height limit or unsafe destinations
leave the column unchanged. Static spikes retain their ownership separately.
Moved positions are persisted with their chunks; their attachment type is
registered before chunk NBT is decoded. Falling waves return only
carried blocks, using the same inventory and scheduled-tick preservation rules.
Every five ticks the bounded live roof-player list is checked for burial; feet
inside the upper fraction of a bedrock block also trigger a safe upward rescue.
Machines whose persistent links or operation data are stored by world position
(laser exchangers, saws, mining cores, scanners and wireless redstone) hold the
column in place instead of losing that data during a generic block transfer.

Natural roof spawning follows the current surface, requires bedrock directly
below the spawn and light at most three, and checks loaded collision space.
Darksts instead sample open air within ten blocks of actual bedrock on a
seeded spike, without requiring ground below their feet. Flat roof rejects them.
The local species limits and biome/fortress restrictions remain in effect.
Underground mobs no longer occupy the roof's entire cap. Creative viewers
activate natural spawning but do not become hostile targets; spectators do not.

## Checks

The full offline build includes deterministic terrain, height limits, tapered
spikes and consecutive-phase continuity checks. Native probes cover full-height
shafts, old-chunk backfill, occupied columns, persistent ownership, light 3/4,
spawning, block/container movement, scheduled ticks and mounted entities.
The private-desktop client probe checks actual bedrock updates and a standing
player's upward displacement, with two framebuffer captures.
It also verifies that a loaded chunk remains still for 25 ticks after that
player moves below the roof. Fixtures restore
their changes and stop with world and Ledger saves completed. Detailed results
are retained under `validation/`.
