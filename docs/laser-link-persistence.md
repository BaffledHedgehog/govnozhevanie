# Laser exchanger persistence

The dimension's `govnoshevanie2/laser_links.dat` remains the primary connection
index. Each endpoint also stores its partner in the persistent chunk attachment
`govnoshevanie2:laser_endpoint_backups`, indexed by the endpoint block position.
Existing primary connections acquire these mirrors when their chunks load.

Chunk-load validation reads the supplied `LevelChunk`, rather than treating an
endpoint as missing when the level's chunk lookup has not published it yet.
Native moving-piston block entities count as the exchanger they carry.

If the primary index loses an entry, loading an endpoint schedules a bounded
check of its partner chunk. Only two checks per dimension can be in flight.
Recovery requires reciprocal endpoint records, both exchanger blocks, and no
conflicting primary connection. Only endpoint chunks are requested. Recovery
also runs without players online. Discovering backups requires loading an
endpoint chunk; it does not scan all region files.

Piston moves transfer both primary entries and their chunk mirrors atomically.
Endpoints awaiting recovery retain their previous position until the partner
acknowledges the move. Loaded reciprocal records are updated as well, including
separate moves of the two ends and trains containing linked and pending blocks.
Breaking an exchanger clears mirrors, including when its primary entry is
already missing. Replacing both blocks does not restore their old connection.
The fractional transmission-loss remainder remains in the primary index; backup
recovery starts a lost remainder at zero (less than one unit of energy).

Connection creation/removal and backup recovery are also written to the server
log with dimension and endpoint coordinates.

Run the native restart checks with:

```
python scripts/check-laser-restart.py --lost-index
python scripts/check-content-edges.py piston-links
```

The first check creates connections, exercises native piston movement while
only chunk backups remain, stops cleanly, removes the fixture's primary index,
and restarts. A third process checks that deliberately destroyed and replaced
endpoints do not reconnect. Test JVMs use two processors and a 2 GB heap.

The December 23 recovery plan distinguishes historical pairs inferred from
Ledger placement sequences from the route through both exchangers at
`2535 70/71 -1314`, explicitly confirmed by the owner. Original index files are
retained outside the live world before applying the recovery.
