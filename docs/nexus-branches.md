# Nexus portal branches

Each completed portal is identified by its source dimension and centre. It
reserves a distinct child world. Reopening that portal retains its destination;
another portal, even in the same dimension, creates another branch. Children
inherit their branch's original return location. Quality uses depth, independently
of the global world ID: first Nexus 1, children 2, grandchildren 3.

A random seed is selected on reservation and persisted with the compiled rules
and routes in `<world>/gv2_nexus/chains.json`. Removing only dimension folders
regenerates terrain using that saved profile, so it deliberately keeps the seed.
Seeds are unique within the saved catalogue, including retired records.

## Local reset

`scripts/reset-local-nexus.py` previews a reset of `server/world`; `--apply` runs
it only with the world stopped and the matching reset-aware build installed.
It removes the Nexus terrain subtree, retires old world records and returns
players saved inside Nexus to the normal spawn without changing inventories.
Existing ordinary-world entrance portals reserve fresh first-depth destinations.

Retired definitions remain available to decode existing generated enchantments
on items. Their dimensions cannot reopen. Global IDs therefore continue above
the retired IDs, while new branches still start at quality depth 1. Deleting
`chains.json` alone would discard those item definitions and is not a safe reset.
One recovery backup is retained under `server/backups/nexus-reset`, outside Git.

## Verification

`scripts/check-nexus-branching.py` checks real activation, independent siblings,
depth-based quality, unique seeds, persisted routes after restart, fresh saves
and retired-registry resets. `scripts/check-local-nexus-reset.py` starts the
normal local save without players, decodes saved inventory stacks through native
registries, then stops and verifies world/Ledger saves. Both use bounded JVMs.
See `validation/nexus-branching.json` and `validation/local-nexus-reset-load.json`.
