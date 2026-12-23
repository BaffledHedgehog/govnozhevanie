# Nexus artifacts and enchantments

## Quality

Quality is a nonnegative fractional number, with no percentage or /100 scale.
For the first Nexus the relative density is `50 * 5^(-q)` for `q >= 0`.
Mean sampled quality grows linearly with branch depth, reaching twice the
first-world mean at depth ten:

```
multiplier = 1 + max(0, depth - 1) / 9
weight(q) = 50 * 5^(-q / multiplier)
```

Thus the first-world weights at qualities 0,1,2,3 are 50,10,2,0.4.
The upper tail never ends;
a weak world can produce an exceptional artifact, and a deep world a weak one.
This describes continuous relative weights, not percentages of exact values.
Native loot and generated mobs sample an exponential distribution. A zero
53-bit random word extends the logarithmic tail by `53 * log(2)` and draws
another word, so the usual approximately 23-quality maximum of one uniform
double is not a configured or fixed-word tail ceiling. The extension and left
conditioning have no arbitrary retry cap; the aggregate expected number of
exponential draws is below two. Overflow/precision exhaustion only saturates
the numeric representation. `sampleFromUnit` remains the deterministic inverse
CDF for tests and explicitly supplied quantiles; production loot/mobs use the
multi-word sampler instead. Loot uses a separate random value for item topology.

Every actual artifact loot roll samples a new nominal utility budget. A finite world
catalogue therefore does not select a fixed handful of artifact qualities.
The native loot function then generates item components and a typed ability,
using a per-item seed. Enchantment levels normally respect their own generated
maximum; an exceptional declining tail remains possible. See
[Enchantment loot](nexus-enchantment-loot.md). The component/ability generators retain a share of the
sampled budget; fixed costs, integer steps and native representation mean the
displayed qualities do not exactly follow the continuous sampling density.
Legacy action items carry their rolled strength in persistent custom data. Quality is then
recomputed from the bonuses that can work on that particular item. Stored books
are rated for their transferable effects; unsupported enchantments on a log
contribute zero. Cosmetic names, sounds and particles contribute no quality.
The typed ability format and its limits are described in
[Generated abilities](nexus-generated-abilities.md).
Native effect requirements and periodic program cadence reduce estimated utility.
Typed item abilities and supported native component changes contribute through
their own utility estimators. This is a nominal gameplay rating, not a measured
DPS result or an absolute ranking across every situation. Concrete reference
values, recipient polarity, native caps, conditions and combination handling are
documented in [Utility metrics](nexus-utility-metrics.md).
The historical utility term is `log(1 + usable_utility) / log(5)`. Final appraisal
also includes practical damage, healing, protection and attribute costs; these
must not be converted back into exponential bonus magnitudes without checking
the complete result.
The inventory shows three decimal places, while persistent metadata keeps the
double value. Native integer levels and floating-point values retain their
technical representation limits; there is no configured quality tier cap.

New creation calibrates all generated mutable bonuses against the sampled
quality using the complete final appraisal: typed abilities, legacy actions,
generated attribute modifiers, durability, tools, food, potions and enchantment
levels. Only the original carrier's intrinsic authored floor can exceed the
sampled budget. An unaffordable minimum generated effect is rejected, rather
than promoted to a new budget. Interpolation uses bounded log-space search;
already found items are not visited or weakened. Ordinary generated mob gear
uses the same budget check without becoming a relic.

New relic creation also checks the completed item's final practical appraisal,
including native enchantment floors and component bonuses. An initial candidate
at quality 10,000 or above has one 10% admission chance. Accepted outliers retain
their full strength, including qualities above 70,000. Rejected candidates receive
at most three complete fresh rolls from the original carrier/enchantment/action
template. The first result below 10,000 is used; retries do not grant additional
chances to admit another outlier or select the weakest of several items.

If all three retries remain outliers or exceed their budgets, the entry produces one ordinary
native item of the same carrier, without the newly generated relic bonuses.
It never removes the loot entry or changes an existing found item. For an
all-outlier source this means 10% admitted relics and 90% ordinary fallbacks;
the fallback frequency for mixed sources depends on their completed candidates.
The gate does not change rarity-budget sampling, appraisal formulas, native loot
entry counts, quality values or already found items during refresh.

Relics are created singly; non-durable relics can stack to 64 and durable
equipment retains the native singleton limit. Old metadata
is refreshed on inventory/menu interactions without changing their item,
enchantments, custom name, unrelated lore/data, or old stack counts.

## Enchantment generation

Definitions are composed from scratch, rather than copying and renaming a
vanilla enchantment. Equipment profiles choose usable item sets and slots;
independent native component effects, value effects and level-based curves
provide their behavior. Revision 3 keeps 27 useful native effect families,
all six value effects and level-based value forms,
context-valid conditions, and all three native enchantment-provider types.
Names use the resource pack's English/Russian generated name components.
Maximum levels have median four. New effects have usable level-one bonuses and
scale with level; cosmetic sounds and level-invariant curse components are not
generated. Riptide and loyalty profiles keep their native activation differences.
Some event effects dispatch saved Java gameplay/cosmetic programs;
there are no generated mcfunction commands or datapacks.

Generated typed effect counts and repeated helpers use uncapped rare tails;
large executions are paced, not truncated. Enchantment definition topology and
native passenger graphs retain separate structural budgets. XP programs create one orb holding
the award rather than splitting a large award into unbounded work. Squared
level values multiply in floating point above level46340, avoiding native
integer overflow while retaining vanilla results for ordinary levels.

Individual component and ability parameters use `NexusRarity` Lomax tails rather
than fixed gameplay ceilings. Their native integer/float/double representations
remain finite. Attribute upper ranges are bypassed server-side for procedural
bonuses; native client display and prediction can still clamp them. See
[High amplifiers](nexus-high-amplifiers.md) for precise client limits.

## Existing worlds

Legacy enchantment IDs and their effects are preserved for found items.
A first restore appends a native `v4/` catalogue and redirects unopened loot
references. The resulting definitions are saved with the world; subsequent
restores keep them. Special-mob loot prefers the new catalogue once present.
This upgrade changes neither terrain nor previously opened inventories.
New loot also replaces supported legacy generated enchantments when a newer
compatible catalogue exists. Existing legacy action items retain their saved
runtime cooldown; newly generated actions use their native item cooldown.
Runtime, descriptions and appraisal resolve that cadence through one helper.

## Validation

- Full offline build includes the distribution rules tests.
- `validation/content-edge-nexus-rewards.json` covers actual native loot,
  item persistence, usable/unsupported bonus scoring and saved catalogue upgrade.
- The real-client Grim registry check verifies item conservation across
  dynamic registry publication and relogin.

The expanded entity selection rules are implemented: native mobs, supported
objects/projectiles and registered custom variants share loaded-only spawning,
explicit exclusions and population limits. Special species, rider graphs and
selected object settings are described in [Generated abilities](nexus-generated-abilities.md).
The raw 26.3 registry catalogue is [Entity types](nexus-entity-types-26.3.md).
