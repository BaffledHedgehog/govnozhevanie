# Generated enchantment loot

New artifact loot rolls an enchantment level independently of its component and
ability strength budget. Ordinary rolls respect that enchantment's own maximum.
Each enchantment has a 1-in-10,000 exceptional roll; excess levels follow a
declining Lomax tail with no gameplay ceiling. Only the native signed integer
representation limits the stored level. The item's rating is then calculated
from its actual effects rather than a requested target rating.

New maximum levels have median four. Generation omits cosmetic and incompatible
families, retains level growth and uses noticeable level-one native bonuses.
The compact artifact tooltip shows activation and up to three effects; saved
programs are retained in full.

Acquisition is scoped to the originating Nexus dimension. Native table candidates,
random/fixed loot, providers, villager loot-based trades and mob equipment use
the level context. Other dimensions and obsolete catalogs cannot enter normal
selection. Existing items and books retain their effects and can be used after
leaving their dimension. Scoped bindings unwind after selection, including errors.

New non-book loot removes an unsupported generated enchantment. Where the same
world's newest catalog has a compatible replacement, it chooses that native
enchantment instead. If none exists, the item retains its component/ability
artifact behavior without an unusable enchantment. Stored enchanted books keep
their transferable enchantments. This processing runs only on newly rolled loot;
existing items retain their enchantments and levels.

Mob equipment distance boosts and legacy mob-loot provenance repairs skip
generated Nexus enchantment IDs. Their native selected or artifact-rolled levels
are retained; ordinary vanilla equipment keeps its existing distance curve.

Catalog revision 3 appends new enchantment and provider IDs when restoring a
revision-2 or older world. Every previously shipped enchantment ID and effect
definition remains available for existing items. Only unopened loot and saved
provider references are redirected to the corrected catalog. Special mob loot
always selects the newest stored catalog revision. Restoring an already upgraded
catalog does not generate another revision.

The pure loot-level test covers maximum levels, exceptional frequency and the
extended tail. Native artifact checks cover level behavior, old definition
preservation, redirected loot/providers and migration idempotence.
