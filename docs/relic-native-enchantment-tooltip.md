# Native enchantment names on relics

Relic lore no longer repeats an enchantment's name and level in a separate
"Enchantments: ..." row. The native enchantment component supplies that list;
generated effect descriptions remain in lore.

Every client projection rebuilds generated lore. Saved direct headers and
headers wrapped in component siblings or translation arguments are removed
without changing the authoritative item or its enchantment levels. Legacy
hidden-component flags are cleared only for a generated enchantment's native
list; unrelated visibility flags and global tooltip hiding remain intact.

The `relic-lore` server probe checks actual Polymer conversion, old saved rows,
effect descriptions, native-list visibility, item preservation and repeated
projection without accumulating duplicate text.

New generated enchantments choose each effect component once, including the
primary component. Generated active abilities also reject repeated semantic
actions with the same target and meaningful spatial context; unused registry
IDs and self-target ranges cannot disguise another copy of the same action.

Saved scalar enchantment effects are composed only for lore, in native order.
For example, `+1`, `x1.05`, `+1` becomes `x1.05, then +2.05`. Independent chance
rolls, different requirements and targets stay separate. Native definitions,
item data and execution are unchanged. Passive attribute rows combine flat and
base-percent additions and multiply final-percent factors. Within one native
ordered attribute list a repeated modifier ID replaces its earlier value;
location-change effects and other activation contexts are kept separate.
Unused zero parts are omitted from combined rows. Adjacent saved healing rows
can sum their displayed healing; exact repeated active actions show an explicit
activation count instead of repeated paragraphs.

The normalization fixture compares 10,000 compositions against native value
effects and checks replacement IDs, target/condition boundaries, source
immutability, fresh enchantment definitions and localized Polymer item lore.

Typed ability actions now include their recipient on the effect line, including
self, event participants, search filter/range and point/block anchors. A direct
participant is qualified by eligibility, and its nearest-target fallback stays
in one contextual detail row. Thus a right-click-in-air effect cannot claim a
clicked creature when the runtime actually searches for a nearby recipient.

Old structured native enchantment labels cached in lore are removed when they
match an actual generated enchantment on the item, including an obsolete level
left by anvil use. Literal user notes, unrelated vanilla labels and arbitrary
user text wrappers remain. Identical generated ID/level entries present in both
native enchantment lists are shown once in the client copy, preferring stored
enchantments on books and applied enchantments elsewhere; differing levels and
the authoritative item remain unchanged. New per-world enchantment catalogues
allocate distinct translated name pairs, avoiding name collisions inside a pool.
