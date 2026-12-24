# Nexus source block-tag expansion

`NexusImportBlockTags.expand(JsonElement, Map<String, List<String>>)` returns a deep JSON copy. The caller supplies already-resolved block IDs; this helper does not read registries, load packs, access the network, or mutate shared tag data.

Known entries are looked up by namespaced tag ID, with or without a leading `#`. Resolved block IDs are deduplicated in encounter order. An unknown tag remains unchanged so the native codec can keep handling native tags. A known tag that resolves to no blocks fails the selected source record instead of inventing a replacement.

The helper expands these contexts:

- `matching_block_tag` feature type to `minecraft:matching_blocks` with the original other properties and resolved `blocks`.
- Block holder strings beginning with `#` in the whitelisted fields `blocks`, `replaceable`, `allowed_blocks`, `valid_blocks`, and `can_place_on` to an array of resolved IDs.
- Ore `targets` entries whose `target` is a `tag_match` RuleTest to one entry per resolved block, using `block_match` and preserving the rest of each entry, including `state`.
- Processor `rules` entries whose `input_predicate` is a `tag_match` RuleTest to one rule per resolved block, preserving rule order and all other fields.

A known `tag_match` RuleTest outside those ore or processor contexts fails with a controlled error. Unknown/native RuleTests remain unchanged. Other uses of block holders may need an explicit whitelist entry when a real source fixture demonstrates the field; arbitrary `#tag` strings are not expanded outside the listed block fields, so tags in item, entity, biome, or other holder contexts are not rewritten accidentally.

Recursion is capped at 128 levels. The combined number of replacement block entries and expanded ore targets/processor rules is capped at 4,096. A tag whose resolved list alone exceeds the cap also fails.
