# Relic utility reference model

The historical `log1p(max(0, net_utility)) / log(5)` conversion still controls
generation budgets and ordinary component/enchantment appraisal. Displayed relic
quality now also considers practical burst damage, life steal and sustained
high-level speed. Neither number has a quality cap. More sampled budget does not
make an unusable modifier valuable. No migrations of intermediate test worlds
are required for this patch.

Practical appraisal preserves the old sample's two 19.387-damage life-steal
attacks at about 11.18 quality and sustained Speed 339 at about 44.07, before
other bonuses. The former now requires an appropriate combat trigger. Harmful
owner effects reduce value; frequent lightning directly above the owner is a
hazard rather than free positive utility. Numerical ability parameters are
calibrated against the sampled budget, with explicit useful minimums. Discrete
native enchantments and component floors can exceed a small sampled budget;
mass reports record these residuals instead of claiming identical sampled and
practical quality histograms.

Native weapon enchantments also have a practical offense floor, separate from
the historical logarithmic budget conversion. It compares damage throughput
with the same unenchanted weapon: arrow base coefficient 2 for bows/crossbows,
reference melee damage 8 otherwise, integer projectile counts and crossbow
charge rate. The floor is extra baseline throughput, without a tier cap. The
pinned `(D + 11.8387876100) * 1.15` crossbow III therefore rates 6.9573 rather
than 1.593. Existing saved relics recalculate on normal legacy refresh without
changing their enchantments or abilities. Stored books evaluate supported
transfer carriers separately, so a sword bonus cannot multiply an unrelated
crossbow charge bonus; unsupported applied enchantments contribute nothing.

Native mining components now also provide a practical quality floor: each extra
20 units of universal block-breaking speed contributes one quality point, while
tool-specific mining efficiency uses 80 units. Extra durability adds half a
point per doubling relative to the ordinary item. These contributions combine
before taking the maximum with the other appraisal floors. Ordinary item stats
and modifiers in unusable equipment slots add nothing. The native regression's
diamond hoe with +800 universal mining speed and 2,000,000 durability therefore
appraises at 45.1617 instead of being compressed to a single-digit rarity tier.

Absorption has a separate protective-HP floor. Native Absorption level L grants
4L temporary HP; the direct `ABSORPTION` action instead stores its exact HP amount.
The floor is protective HP times estimated duration/renewal coverage, bounded
only at full coverage. Chance, trigger opportunity, cooldown and ability-condition
availability affect renewal time. Thus owner Absorption 3930 lasting ten hours,
renewable once per second, contributes 15,720 quality rather than a logarithmic
single-digit score. A one-tick shield on a ten-minute cooldown contributes far
less. Saved item abilities, generated native enchantments and legacy `totem`
programs share this rule. Native effects aimed at the opponent do not count as
the owner's protective HP. Repeated overlapping shields use their strongest
floor rather than adding the same protection repeatedly. Higher shield amounts
have no artificial quality tier limit.

Passive self-cleansing programs intercept native effect insertion/refresh,
forced refresh and instantaneous potion entrypoints before attributes or damage
apply. Their original periodic trigger is a state requirement: a mounted cleanse
still requires a vehicle. Chance, health/flag conditions and the shared ability
cooldown are retained. Empty pure cleansing timers do not spend a proc. Manual
cleanses remain manual, ordinary inventory items do not become active equipment,
and only explicit inventory triggers operate from storage slots. Reentrancy is
guarded per recipient so one actor's Nexus cast can still be stopped by another
actor's protection. Existing effects retain periodic cleanup as well.

Beneficial defensive item procs on taking damage or blocking protect the bearer:
healing, shields, absorption, useful potions and cleansing no longer select a
random animal or another nearby recipient. The same narrow repair runs on saved
relic refresh, preserving power, duration, trigger, chance and cooldown. Hostile
retaliation and manual support targeting remain unchanged; mob-authored programs
keep their separate target policy. Lore explicitly names the bearer or the other
target/filter and search radius instead of silently hiding recipients. The pinned
saved diamond spear is checked through native skeleton-arrow damage before and
after repair, including real Resistance mitigation.

Generation no longer selects death triggers. Armor cannot acquire shearing or
held-use programs, and ranged weapons/swords/spears cannot acquire mining or
smelting programs. A furnace program exclusively grants extra output, bonus XP
or cooking speed. Native cooking reads its held/equipped ratings before the
recipe completes; taking the result does not trigger a second bonus. The same
three ratings are available as artifact stats.

New generated status durations are expanded fifteenfold with a ten-second
minimum; composed actions also get at least a six-block radius. Search/aim
ranges are expanded fourfold with a twelve-block minimum. These generation-time
expansions run once, and budget calibration preserves their duration/range.
Environment/subtype triggers do not additionally require health windows and
another movement/environment flag. Other triggers can have a flag or a health
window. Terrain-specific actions such as web clearing require an aimed manual
interaction, rather than a timer in lava. Helpful recipient searches are centered
on the user so a large offset does not move their entire search area underground.

Calibration preserves useful numeric floors, including sixty air ticks and at
least one XP/food/repair point; those actions cannot silently become zero.
Lightning count creates the actual number of native bolts and also contributes
to appraisal. Placement, transmutation and liquid replacement refuse unbreakable
blocks and block entities; after a successful change they emit the old state's
native loot using the relic as the tool. A failed or same-state replacement
emits no loot. Converting a block to a falling entity retains its existing
negative-hardness guard and rollback when spawning fails.

The model appraises bonuses relative to the original item and selected vanilla
potion variant. Native enchantments use the reference cases documented in
[Native enchantment appraisal](nexus-enchantment-metrics.md). Generated abilities
use a ten-second reference encounter, with these explicit weights:

| Action family | Appraisal |
| --- | --- |
| Direct damage, healing, absorption | Four HP per utility unit; healing respects a 20 HP recipient. Setting health compares the resulting health to a 10 HP reference recipient, rather than counting a large enemy heal as damage. |
| Temporary attributes | Native additive/base/total operations against reference equipment values. Movement uses 0.1 base, damage 8 HP, attack speed 4, health 20, armor 15. Zero-base multiplication contributes zero. Ambiguous size, gravity, camera and waypoint values do not automatically count as bonuses. |
| Status effects | Specific effect, amplifier and recipient matter. Resistance ends at immunity, poison/regeneration/wither use their tick interval, level-independent effects do not grow just because amplifier grows. |
| Fire, freezing | Active-time value; freezing below its native damage threshold is not free damage. Extinguishing the just-applied fire removes its value. |
| Impulse, teleportation | Logarithmic distance/impulse utility; changing the velocity and then stopping it does not count both results. |
| Food, saturation, air, repair | Native hunger/saturation/air/item durability limits. XP uses the actual integer award. Count does not multiply actions whose execution ignores count. |
| Projectiles | Per-type damage/utility. Arrow speed affects its damage; fireball speed does not automatically increase its explosion damage. Count multiplies projectiles actually requested. |
| Summons | Small utility for uncontrolled entities, not an assumption that they become friendly attackers. |
| Items | Count and a small explicit material-value table, rather than projectile damage. |
| Explosion, fangs, lightning | Damage and area/count. An explosion's strength matters as well as radius. |
| Block/crop/liquid operations | Small task utility; these are neither arbitrary combat damage nor automatically multiplied by unused count. |
| Mount/leash/farm interactions | Small contextual utility; anger and making an entity younger are not assumed universal benefits. |
| Sounds, particles, looking | Zero gameplay utility. |

The action switch covers 77 primitive actions plus the dispatcher for
[200 composed active actions](nexus-active-actions.md). Unknown future kinds
require a deliberate metric. This is a comparison model, not a simulator of every
fight, economy, terrain or player's intent.

## Cadence, conditions and recipients

Regular active/attack events use one opportunity per second, incoming damage
one per two seconds, kills/consumption one per five seconds, crafting operations
one per twenty seconds, transitions/totem saves one per two minutes, and
death/login/respawn one per twenty minutes. Native ability timers really execute
once per second. These are explicit reference frequencies, not measured player
statistics. Cooldowns and the geometric wait for a successful chance roll both
reduce activation rate; a failed roll does not start cooldown.
Timed coverage uses the renewal expression
`E[min(interarrival, duration)] / E[interarrival]`: a rare ten-second buff is not
automatically treated as permanent merely because its average interval is ten
seconds.

Health windows, minimum event amounts and extra environmental flags reduce
availability. Impossible ground/airborne, water/burning and lava/wet intersections
score zero. Generation removes those contradictions rather than minting a dead
primary ability. A full-health timer cannot earn quality for healing its owner.

Damage to the owner is a cost; healing an enemy is a cost. Helpful effects on
animals or uncertain nearby recipients have lower reference value than helping
the owner. Undead targets invert instant health/damage and reject poison and
regeneration. Area targeting uses a reference crowd of at most four expected
targets, approached smoothly with range, rather than inventing infinitely many
victims. Execution keeps its normal uncapped, queued target semantics.

## Combinations

- Multiple native enchantments are evaluated together in their execution order,
  before native caps. Damage, additional arrows and shorter charge time also
  have a multiplicative throughput term.
- Identical ability statuses do not sum their amplifiers; their useful uptime
  cannot exceed 100%. Clear-effect/all-effect operations remove earlier statuses
  on the same recipient. Absorption/health setters replace earlier setters.
- Immediate direct damage respects the native hurt delay rather than adding
  every same-tick hit. Temporary attribute modifiers compose their native
  operations, with distinct modifier IDs and shared active-time intervals.
- New ability rolls discard immediate status/fire/velocity cancellation and
  redundant status duplicates. If the resulting program has no positive utility,
  it receives a usable primary action. Parameters and count retain rare tails.
- Costs from components and abilities reduce the item's combined utility, rather
  than being discarded before positive enchantments are counted.
- Consumable value includes use duration/cooldown; food is limited to 20 hunger
  and saturation. Potion effects are compared to their selected native baseline,
  and harmful drinking/offensive throwing have opposite recipient polarity.

The generator does not synthesize arbitrary AI. This change does not add forced
chunk loading, world scans, client shaders or new player-facing test commands.

## Checks and remaining assumptions

`NexusEnchantmentMetricChecks`, `NexusComponentMetricChecks` and
`NexusAbilityMetricChecks` cover reference values, native saturation, ordering,
recipients, overlaps, synergies and generated-program viability. Native player
fixtures execute saturation, status application/removal and extinguishing.
Existing reward/ability runtime checks continue to exercise codecs, conservation,
callbacks and persistence. Results belong in `validation/` after running them.

Cross-item builds, all hostile AI behavior, player aim, terrain availability,
every registry entity's economic value and every possible ability combination
remain approximations. A high score is not a guarantee of higher DPS in every
encounter. This patch makes assumptions inspectable and tests counterexamples;
it does not claim exhaustive gameplay testing of the combinatorial space.
