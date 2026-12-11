# Conveyor routing validation

Full offline build passed, including content, generation and texture rules.
Final built jar SHA-256: `2a772c377e4f96eeb58d7800e96043710b1d3d99a5f1df138b3a8b03667c1be1`.

- Routing: 39 native checks. Both recipes and four block tags, all six incoming
  directions, five round-robin exits, stable route selection, no air exits,
  upper/lower containers, distinct crossing flows, and empty-node crafter resume.
- Native movement: 9 paths. Seven item routes include horizontal chains, both
  vertical directions, turns up/down and a capped riser. Two paths move a living
  pig, including a vertical-to-horizontal turn. The probe never teleports entities
  along these paths, alternates block processing order, and conserves all 17 items.
- Actual copper circuit: 9 checks. All three belt types operate from one voltage
  point without consuming it; loss of supply stops movement; all 51 items remain.
- Existing blocked-cap queue: 6 checks passed.
- Existing factory queues and item expiration: 34 checks passed.

The routing/crafter report identifies the final jar. The remaining reports identify
its predecessor; the only subsequent production change resumes adjacent automated
crafters even when a junction has no incoming entities. Both variants of that case
are covered on the final jar. Reports retain the actual tested jar hashes.

All tests ran serially on the reused isolated server, with two processors, a 2 GB
heap and below-normal priority. Owned blocks, inventories, entities and temporary
forceloads were restored, servers stopped, and Ledger drained before the next run.
No remote hosting deployment or gameplay-client movement claim is made.
