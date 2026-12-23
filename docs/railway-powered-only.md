# Railway charger: powered rails only

Special charger power travels through exactly `minecraft:powered_rail`, including
slopes. Ordinary, detector and activator rails interrupt its graph. The native
redstone signal emitted by the charger remains 15; ordinary redstone can still
power nearby rails independently. Existing graph budgets, saved unloaded-route
traversal and asynchronous saved-chunk discovery are unchanged.

The old saved graph stored rail shape without its block identity. Version 2
uses an explicit versioned envelope. Old list data remains readable, but its
ambiguous rail nodes are removed before graph processing. Charger and solid
relay identities remain. Only chunks referenced by those old rail nodes are
queued for bounded palette reindexing; no chunks are generated or loaded into
the live world. Both loaded and saved palette classifiers accept only powered
rails. Pending reindex chunk coordinates are persisted so shutdown during the
migration resumes safely on the next launch. Completed migration is not repeated.

The native railway fixture now inserts ordinary, activator and detector rails
into a charged 64-block route and checks far-end deactivation and recovery.
Its codec checks cover legacy invalidation, new-format persistence and interrupted
migration recovery. Existing slope and 5000-rail unloaded-route checks remain.

The optional `--plain-gap` two-process case stores an ordinary rail in a saved
middle chunk, removes that chunk from the index, then restarts with only the far
endpoint loaded. It verifies that disk palette discovery excludes the gap,
neither the far segment nor a new extension inherits charge, and replacing that
gap with a powered rail restores charge while the charger remains unloaded:

```
python scripts/check-content-edges.py railway-charger --phase prepare --plain-gap
python scripts/check-content-edges.py railway-charger --phase verify --plain-gap
```
