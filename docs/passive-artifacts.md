# Relics and passive artifacts

Generated Nexus loot retains its existing IDs, components and abilities, but is
now labelled **Relic**. Nine marked relics in a crafting table produce one new
passive artifact. Its initial value is the sum of their displayed qualities
(rounded to three decimals, just as on the relics), multiplied by a random
factor between 1 and 1.5. That roll is fixed by the input set and never reduces
the ingredients' summed value. Ordinary items with the same
names or item types do not qualify. Native recipe-book placement also filters
for the relic marker. Input order and repeated previews cannot reroll the result.
The crafting result preview shows only current and maximum value. Native player
crafting and Crafter completion reveal the sealed stats without changing them.
Each artifact receives a seed-derived tint that survives upgrades and saves.

Relics stack to 64; fresh generated loot still contains only one copy per relic
roll. Durable carriers retain server durability. Their client projection uses
stackable components and a durability lore line; a thrown trident consumes and
wears only its thrown copy. Native attribute rolls retain their 50% chance and
use beneficial directions, native limits and attribute-specific precision.
Fractional movement bonuses use percentages instead of tiny flat numbers.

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
same stats. Upgrade progress is shown in lore. Artifacts stack to twelve; native
damage components are removed because Minecraft forbids stackable damageable
items. A zero-quality recipe still
produces a valid zero-value artifact with no bonuses and no upgrade capacity.

## Shared bag

Recipe: shulker shell above and below a row of Ender Eye, Bundle, Artifact.
Every physical bag presents its carrier's same twelve artifacts, just like a personal
Ender Chest. Storage is owned by player UUID in overworld saved data; neither
the physical bag nor an item component contains copies of that inventory.
Passing a bag to another player opens that player's own storage.

Only valid passive artifacts enter the native bundle interface. Their maximum
stack size of twelve gives each artifact a native bundle weight of 1/12.
Capacity counts items, including identical artifacts sharing one row. Relics,
ordinary items and nested bags are rejected. Native insertion, extraction and
selection operate on shared owner storage; immutable recipient snapshots supply
the bundle tooltip. Bag contents survive death, dimension changes and restarts.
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
blocks per player per tick. The spherical frontier has no fixed radius; one
point of vein bonus requests one additional successful break. Walking away does
not cancel it, and equivalent native stack copies retain the job. A real tool
change, dimension change or exhausted loaded frontier still ends it. A new
manual mining action replaces the previous pending action. No global per-tick
block scan is added.

Runtime and native-client results, valuation samples and their limitations are
recorded in `validation/passive-artifacts.json` and
`validation/passive-artifact-client-sodium.json`.

The full 128-stat catalogue, attribute IDs and initial coefficients are listed in
[`artifact-attributes.md`](artifact-attributes.md). Twenty-six stats modify
native player attributes; 102 are additional server-only attributes.
Post-hit immunity extends the actual server damage cooldown rather than the
red hurt animation, and stacks onto Machinegun's shorter base window.

Artifact stat rolls now store their flat/relative mode separately. See artifact-attributes.md for units, coefficients and zero-base percentage behavior.

Balance version 2 strengthens initial flat rolls by 2-10 times according to their native units and relative rolls by five. Existing sealed rolls migrate once without changing their seed, selected stats, modes, value or progression. The effective coefficient table is in `artifact-attributes.md`; zero-based relative ratings still require a flat source.

Smelting output, experience and speed are zero-based furnace ratings. The last player to open the furnace supplies active artifact and held/equipped relic bonuses while online. See `artifact-attributes.md` for native cooking, output-room and XP-claim behavior.


## Saved-item rebalance (24 December 2026)

Only the largest legacy rolls are eligible: actual relic quality at least1000
and crafted artifact original value at least1000000. Smaller rolls remain intact
even when their older sampled budget was lower.

Old relic creation used exponential powers without a complete final budget. The
current creation budget does not retroactively fix those saved components.
`RelicBalanceMigration` now calibrates legacy items against their persisted
`sampled_budget`, including attributes, tool speed/durability, typed abilities,
generated enchantment levels and legacy program strength. Native/authored
bonuses stay intact. If an item predates saved budgets, a stable item fingerprint
supplies a fallback roll at the saved origin's depth (first Nexus only if no
origin survives). Indivisible excessive generated enchantments are removed;
meaningful typed effect minima are balanced through proc probability. An
unscalable historical action falls back to the authored carrier components,
retaining the item and its recovery receipt.
Existing correctly budgeted fresh rolls are not resampled.

The existing bounded legacy-item walk covers login inventory and ender chest,
opened container slots, dropped items on entity load, charged projectiles,
shulkers and nested bundles. Container slot layout and bundle selection survive;
changed menu slots are marked dirty. Offline items migrate when next loaded into
these paths; this does not scan or force-load the world. One version marker makes
repair idempotent. A native component snapshot inside repaired relic data retains
the old generated state for recovery, excluding unrelated cargo and lore.

Old crafted artifacts never recorded their nine consumed relics, so exact
ingredient-based reconstruction is impossible. Their legacy original value x
uses this targeted unbounded correction:

```
x < 1000000: x
x >= 1000000: 64 + 9 / ln(5) * ln(1 + (x - 64) / 9 * ln(5))
```

Values below one million are unchanged. Stat IDs, relative/flat forms, sealed roll
factors, reached level, fractional level progress and normalized consumed-value
investment survive. Bases are rescaled with each stat's current value curve;
repaired donors cannot credit their obsolete billions in the anvil. The complete
old artifact marker is retained in `economy_backup`. Newly crafted artifacts
carry the current economy version and do not undergo this legacy correction.

Native regression `validation/content-edge-relic-migration.json` includes a
read-only copy of the affected owner's real bag: 850064639985.3052 becomes
207.9789295668, 5530809.65297 becomes141.1949329151, all occupied slots and levels
survive and a native serialization/reload makes no further changes.

## Health across reconnects

Native player loading reads/clamps saved Health before bag passives return.
Disconnect cleanup must also leave the outgoing player's transient maximum in
place until native saving finishes. The load hook remembers only the HP lost to
loading's clamp and restores it once after the final maximum is applied. It
retains intervening damage, respects a reduced final maximum, does not heal on
ordinary stat refresh and cannot resurrect a dead player. Native save/load and
disconnect checks are in `validation/content-edge-artifact-health.json`.
