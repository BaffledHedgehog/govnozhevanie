# Relics and passive artifacts

Generated Nexus loot retains its existing IDs, components and abilities, but is
now labelled **Relic**. Nine marked relics in a crafting table produce one new
passive artifact. Its initial value is the sum of their displayed qualities
(rounded to three decimals, just as on the relics), multiplied by a random
factor between 0.5 and 1.5. That roll is fixed by the input set. Ordinary items with the same
names or item types do not qualify. Native recipe-book placement also filters
for the relic marker. Input order and repeated previews cannot reroll the result.

Relic quality grows linearly with Nexus depth: its distribution is scaled by
`1 + (depth - 1) / 9`, with the first Nexus numbered one. The average and every
quality percentile are doubled at Nexus ten and tripled at Nexus nineteen.
The first-Nexus density keeps weights 50, 10, 2, 0.4 at qualities 0, 1, 2, 3.
Rare high qualities remain unbounded. Actual displayed quality also reflects
the generated item's usable bonuses, so crafted artifact values vary.

An artifact has one main stat and two to four distinct substats. Its original
value and stat seed never change. The upgrade ceiling is twenty times its
original value. An anvil feeds the second artifact's current value into the
first, retaining the first artifact's ceiling, seed and stats. Value beyond the
ceiling is consumed with the donor. The native anvil charges the normal
one-level-equivalent absolute XP price, plus any applicable rename adjustment.

There are twenty equally spaced upgrades between the original value and the
ceiling (fresh artifacts are level 0). Each upgrade multiplies the main bonus by
1.03-1.07. Substats change only at levels 4, 8, 12, 16 and 20: a new distinct
substat is added if fewer than four are visible; otherwise one randomly selected
substat is multiplied by 1.02-1.10. Adding a stat uses that milestone instead of
also upgrading another substat. Future names and base values are sealed in item
data and persist across saves. Rolls are reproducible
from the artifact seed, so splitting upgrades across several donors gives the
same stats. The durability bar shows progress through this upgrade interval.
It is a progress display, not repairable tool wear. A zero-quality recipe still
produces a valid zero-value artifact with no bonuses and no upgrade capacity.

## Shared bag

Recipe: shulker shell above and below a row of Ender Eye, Bundle, Artifact.
Every physical bag opens its carrier's same twelve slots, just like a personal
Ender Chest. Storage is owned by player UUID in overworld saved data; neither
the physical bag nor an item component contains copies of that inventory.
Passing a bag to another player opens that player's own storage.

Only valid singleton passive artifacts enter the twelve slots. Relics, ordinary
items and nested bags are rejected. The native vanilla-client menu uses two
chest rows with six usable cells in each row; the remaining cells are inert
separators. Bag contents survive death, dimension changes and normal restarts.
Bonuses require a living, nonspectator owner carrying at least one bag. More
bags do not multiply effects. Taking an artifact out or losing the last carried
bag removes its bonuses on the next server tick.

## Scaling and resource bounds

Initial bonuses use a stat-specific coefficient times the square root of the
initial value. Main stats use a 1.8 multiplier; substats use 0.45-0.75. Numerical
attributes add in their native units; speed ratios multiply their native base.
Protection and chance ratings use diminishing returns rather than an arbitrary
artifact-quality cap. Fractional discrete bonuses use probabilistic rounding or
saved per-session credit. Additional server-only attributes are not synchronized
to unmodified clients.

Vein mining uses native permissions, drops and tool durability and does not load
chunks. Its queued work checks at most 256 positions and breaks at most 32
blocks per player per tick, within eight blocks of the original break. A new
manual mining action replaces the previous pending action. Frost walking also
uses a bounded local work budget. Neither adds a global per-tick block scan.

Runtime and native-client results, valuation samples and their limitations are
recorded in `validation/passive-artifacts.json` and
`validation/passive-artifact-client-sodium.json`.

The full 134-stat catalogue, attribute IDs and initial coefficients are listed in
[`artifact-attributes.md`](artifact-attributes.md). Twenty-six stats modify
native player attributes; 108 are additional server-only attributes.
Post-hit immunity extends the actual server damage cooldown rather than the
red hurt animation, and stacks onto Machinegun's shorter base window.

Artifact stat rolls now store their flat/relative mode separately. See artifact-attributes.md for units, coefficients and zero-base percentage behavior.
