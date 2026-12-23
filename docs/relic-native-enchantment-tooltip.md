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
