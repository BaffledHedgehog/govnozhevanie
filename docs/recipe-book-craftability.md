# Custom recipe-book availability

Recipe icons and craftability are separate protocol fields. Polymer's vanilla
ingredient fallbacks describe native carrier items, so a client can count an
ordinary carrier as a custom ingredient even when the displayed icon is correct.

`RecipeBookCraftability` retains normal ingredient requirements for ordinary
recipes. For recipes with Polymer item ingredients and the component-sensitive
relic recipe, it computes availability from actual inventory and input-grid
stacks. Capacity-aware matching prevents one stack unit from satisfying multiple
overlapping ingredients. Crafting results, carried cursor stacks and container
storage do not become extra crafting inputs.

Affected entries retain their IDs, groups, icons and native placement behavior.
An empty optional requirement list marks them unavailable; a present empty list
marks them available. Native server placement still checks the real ingredients.
Initial recipe-book packets are corrected immediately. Menu slot listeners queue
availability changes, with at most 64 entries per player per tick; idle players
do not rescan their recipes. Updates suppress notifications and highlights.

`python scripts/check-content-edges.py recipe-craftability` encodes and decodes
the complete native recipe display entry, then invokes its client craftability
method with carrier-only, partial, complete and removed ingredients. It also
checks overlapping ingredient capacities, marked relics, native inventory/grid
updates and the serialized piston/crafter/brain hints.
