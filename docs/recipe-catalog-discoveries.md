# Catalogue discoveries

Quest journals have visible item discoveries. The engineer, necromancer and
alchemist journals branch directly from the catalogue root. They are found in
village chests (`StoryLoot`). Their children are the Mechanism Heart, Crimson
Heart and Transforming Lens. The Lost Engineer journal follows the Resonator,
and the Silicon Smelter follows that journal. Its description points to the
large metal deposits near the Nether roof. The Cartographer Bag is a separate
root discovery with the master cartographer purchase hint.

The audit also adds the Dragon Chestplate, Entity Tracking Card, both
microprocessor development books, both librarian journals, the platinum map,
three generator instructions and both raw ores. Their hints follow actual
End-ship rewards, surveillance actions, villager offers and ore-biome tags.
Only internal display carriers are omitted: inserted Nexus keys, portal
surfaces, unloading arrows, Phaseleon echo, scope control, drill beams and saw
blades. Pencil colors and voltmeter woods keep their existing grouped nodes.

Every displayed custom-item node accepts obtaining its represented item as an
alternative to the existing recipe-unlock criteria. The Nexus-entry milestone
still requires actually entering a Nexus. Display-less compatibility aliases
and real recipe-unlock advancements are unchanged; catalogue nodes grant no
recipes. Parent changes affect layout only.

Native inventory events enqueue a bounded catalogue reconciliation of the
whole carried inventory. This also discovers an already-carried item when the
changed slot contains something else. Work is deduplicated and shares the
existing 256-entry server-wide tick budget. Further changes during a pass
request one more pass without resetting its progress. There is no idle scan.

`scripts/generate-recipe-catalog.py --check` checks the reproducible data.
`RecipeCatalogFixture` validates the requested parent edges, actual native
inventory acquisition of every visible item, and Crimson Heart backfill from
an unrelated-slot event. It also checks the real client's catalogue widgets.
